package dev.sluide.editors.intelligence.binding

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.TextChange
import java.nio.file.Path
import java.util.concurrent.Executor
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

private val log = System.getLogger(SourceRunner::class.java.name)

private val MIN_SOURCE_DELAY = 300.milliseconds
private const val MILLIS_PER_MIB = 200L
private const val MIB = 1_048_576L

/**
 * How long after a change an in-process source runs over a text of [length] chars again: `max(300 ms, 200 ms per MiB)`.
 */
internal fun sourceDelay(length: Int): Duration = maxOf(MIN_SOURCE_DELAY, (length * MILLIS_PER_MIB / MIB).milliseconds)

/**
 * Runs an in-process source over one editor's text in the background (ADR 0196, ADR 0197): at once, then [sourceDelay]
 * after the last change, on a snapshot of the text on [executor], the result back through [dispatch]. At most one run is
 * out at a time: a change cancels it (its `cancelled()` turns true), and the next one starts when the delay since the
 * last change has passed and the one out has ended. A result for another [version] of the text than the current one is
 * dropped; a source that throws is logged (as [label] and its exception's class only, as its message may quote the
 * text) and counts as a `null` result. FX thread, except [compute].
 *
 * @param label names the source in the log, e.g. `JSON diagnostics`.
 * @param compute the source's work on the editor's file and a snapshot of its text, off the FX thread; returns early
 *   (any result) once its `cancelled()` is true.
 * @param changed told after each raise of [version] (a change of the text, [fileChanged]): [result] is stale now.
 * @param arrived told with each result for the current version (`null` after a failure), once it is [result].
 */
internal class SourceRunner<T : Any>(
    private val editor: ExtensibleCodeEditor,
    private val label: String,
    private val executor: Executor,
    private val dispatch: (Runnable) -> Unit,
    private val schedule: (Duration, () -> Unit) -> AutoCloseable,
    private val compute: (Path, String, () -> Boolean) -> T?,
    private val changed: () -> Unit = {},
    private val arrived: (T?) -> Unit,
) : AutoCloseable {
    /** The version of the editor's text: one more with each change, and with each [fileChanged], since the start. */
    var version = 0
        private set

    /** The version of the text [result] was made for, `null` before the first result. */
    var resultVersion: Int? = null
        private set

    /** The last result kept, made for the text at [resultVersion]; `null` before the first and after a failure. */
    var result: T? = null
        private set

    /** Whether [result] was made for the editor's text as it is now, so its offsets fit it. */
    val fresh: Boolean get() = resultVersion == version

    /** The run out now, at most one. */
    private var running: Run? = null

    /** The delay since the last change, while it runs. */
    private var timer: AutoCloseable? = null

    /** Whether the delay since the last change ended while a run was out: the next starts when it ends. */
    private var due = false

    /** The text's length, followed through the changes, so a change need not read the whole text. */
    private var length = editor.text.length
    private var closed = false

    /** What [runNow] hands the result for the current version to. */
    private val waiting = mutableListOf<(T?) -> Unit>()

    /** One run over the text at [version]; [cancelled] is read on the run's thread. */
    private class Run(
        val version: Int,
        val text: String,
    ) {
        @Volatile
        var cancelled = false
    }

    private val changes = editor.onTextChange(::textChanged)

    init {
        start()
    }

    private fun textChanged(change: TextChange) {
        length += change.inserted.length - change.removed.length
        raiseVersion()
        due = false
        timer?.close()
        timer =
            schedule(sourceDelay(length)) {
                timer = null
                if (running == null) start() else due = true
            }
    }

    /**
     * The editor's file was renamed and the source still applies: the result was made for the old name, so the version
     * is raised (a result out now is dropped) and the source runs again at once, or as soon as the run out has ended.
     */
    fun fileChanged() = rerun()

    /**
     * The source's result may differ for the same text and name now (a rename, `refreshSources`): the version is raised
     * (a result out now is dropped) and the source runs again at once, or as soon as the run out has ended; the last
     * result stays until then.
     */
    fun rerun() {
        raiseVersion()
        timer?.close()
        timer = null
        if (running == null) start() else due = true
    }

    /** The text is another one now: the run out is cancelled, [runNow]'s callers get nothing, [changed] is told. */
    private fun raiseVersion() {
        version++
        running?.cancelled = true
        val dropped = waiting.toList()
        waiting.clear()
        changed()
        dropped.forEach { it(null) }
    }

    /**
     * Calls [then] with the result for the text as it is now: at once while [fresh], else when the run for this text
     * has ended, started now unless one for it is out (a run out for an older text ends first, never beside it).
     * `then(null)` when the text changes before that (at the change) or the run fails; never after [close].
     */
    fun runNow(then: (T?) -> Unit) {
        if (closed) return
        if (fresh) {
            then(result)
            return
        }
        waiting += then
        val out = running
        if (out?.version == version) return
        timer?.close()
        timer = null
        if (out == null) start() else due = true
    }

    private fun start() {
        val file = editor.file.value
        val run = Run(version, editor.text)
        running = run
        executor.execute {
            val outcome = runCatching { compute(file, run.text) { run.cancelled } }
            dispatch { finished(run, outcome) }
        }
    }

    private fun finished(
        run: Run,
        outcome: Result<T?>,
    ) {
        if (closed) return
        running = null
        outcome.onFailure {
            log.log(System.Logger.Level.WARNING, "The $label source failed: ${it.javaClass.name}")
        }
        if (run.version == version) {
            result = outcome.getOrNull()
            resultVersion = run.version
            arrived(result)
            val ready = waiting.toList()
            waiting.clear()
            ready.forEach { it(result) }
        }
        if (due) {
            due = false
            start()
        }
    }

    /** Stops following the text; a run out is cancelled and its result ignored. */
    override fun close() {
        closed = true
        changes.close()
        timer?.close()
        timer = null
        running?.cancelled = true
        running = null
    }
}
