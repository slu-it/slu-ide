package dev.sluide.codeintelligence.diagnostics

import dev.sluide.codeintelligence.DiagnosticsSource
import dev.sluide.codeintelligence.SourceDiagnostic
import dev.sluide.codeintelligence.SourceFix
import dev.sluide.fileviewers.ExtensibleCodeEditor
import dev.sluide.fileviewers.StyledRange
import dev.sluide.fileviewers.TextChange
import java.util.concurrent.Executor
import kotlin.time.Duration

private val log = System.getLogger(SourceDiagnosticsRunner::class.java.name)

/**
 * The diagnostics of one editor from a [DiagnosticsSource] (ADR 0196): analysed at once, then [sourceDelay] after the
 * last change, on a snapshot of the text on [executor], the result back through [dispatch]. At most one analysis is out
 * at a time: a change cancels it (its `cancelled()` turns true), and the next one starts when the delay since the last
 * change has passed and the one out has ended. A result for another [version] of the text than the current one is
 * dropped; a source that throws is logged (its exception's class only, as its message may quote the text) and shows
 * nothing. Shown as the overlay layer [DIAGNOSTICS_LAYER], which follows edits, and through [shown] (the gutter);
 * between runs the diagnostics follow the edits ([followEdit]). FX thread, except the analysis.
 */
internal class SourceDiagnosticsRunner(
    private val editor: ExtensibleCodeEditor,
    private val name: String,
    private val source: DiagnosticsSource,
    private val executor: Executor,
    private val dispatch: (Runnable) -> Unit,
    private val schedule: (Duration, () -> Unit) -> AutoCloseable,
    private val shown: () -> Unit,
) : DiagnosticsOwner,
    AutoCloseable {
    /** The version of the editor's text: one more with each change since the runner started. */
    var version = 0
        private set

    /**
     * The version of the text the diagnostics shown were made for (no diagnostics after a failure), `null` before the
     * first result; while it equals [version] the offsets of their fixes fit the editor's text ([fixesAt]).
     */
    var analysedVersion: Int? = null
        private set

    /** Whether a result has come in yet; `false` right after opening, when the quick fixes cannot know. */
    val checked: Boolean get() = analysedVersion != null

    private var placed: List<PlacedDiagnostic> = emptyList()

    /** The overlay ranges last set, followed through the edits as the editor follows them. */
    private var shownRanges: List<StyledRange> = emptyList()

    /** The analysis out now, at most one. */
    private var running: Run? = null

    /** The delay since the last change, while it runs. */
    private var timer: AutoCloseable? = null

    /** Whether the delay since the last change ended while an analysis was out: the next starts when it ends. */
    private var due = false

    /** The text's length, followed through the changes, so a change need not read the whole text. */
    private var length = editor.text.length
    private var closed = false

    /** One analysis of the text at [version]; [cancelled] is read on the analysis thread. */
    private class Run(
        val version: Int,
        val text: String,
    ) {
        @Volatile
        var cancelled = false
    }

    private val changes = editor.onTextChange(::changed)

    init {
        start()
    }

    override fun diagnostics(): List<PlacedDiagnostic> = placed

    /**
     * The fixes of the diagnostics at [start, end) as the quick fixes of ADR 0148 pick them (at a caret those it is in
     * or at either end of, with a selection those overlapping it), in their order; their edits' offsets fit the
     * editor's text. `null` while the text changed since the shown diagnostics were found, or before any were.
     */
    fun fixesAt(
        start: Int,
        end: Int,
    ): List<SourceFix>? =
        if (analysedVersion != version) {
            null
        } else {
            diagnosticsFor(placed, start, end).flatMap { at ->
                // placeSourceDiagnostics alone sets the data, always to the finding's fixes.
                @Suppress("UNCHECKED_CAST")
                at.diagnostic.data as List<SourceFix>
            }
        }

    private fun changed(change: TextChange) {
        version++
        length += change.inserted.length - change.removed.length
        running?.cancelled = true
        placed = followEdit(placed, change)
        shownRanges = diagnosticRanges(placed)
        due = false
        timer?.close()
        timer =
            schedule(sourceDelay(length)) {
                timer = null
                if (running == null) start() else due = true
            }
    }

    /**
     * The editor's file was renamed and the source still applies: what shows was found for the old name, so it goes
     * (a result out now is dropped) and the source analyses again at once, or as soon as the analysis out has ended.
     */
    fun fileChanged() {
        version++
        running?.cancelled = true
        timer?.close()
        timer = null
        placed = emptyList()
        show()
        if (running == null) start() else due = true
    }

    private fun start() {
        val file = editor.file.value
        val run = Run(version, editor.text)
        running = run
        executor.execute {
            val result = runCatching { source.analyze(file, run.text) { run.cancelled } }
            dispatch { finished(run, result) }
        }
    }

    private fun finished(
        run: Run,
        result: Result<List<SourceDiagnostic>>,
    ) {
        if (closed) return
        running = null
        result.onFailure {
            log.log(
                System.Logger.Level.WARNING,
                "The $name diagnostics source failed: ${it.javaClass.name}",
            )
        }
        if (run.version == version) {
            placed = result.map { placeSourceDiagnostics(name, it, run.text) }.getOrDefault(emptyList())
            analysedVersion = run.version
            show()
        }
        if (due) {
            due = false
            start()
        }
    }

    private fun show() {
        val ranges = diagnosticRanges(placed)
        if (ranges != shownRanges) {
            editor.overlay(DIAGNOSTICS_LAYER, ranges, true)
            shownRanges = ranges
        }
        shown()
    }

    override fun close() {
        closed = true
        changes.close()
        timer?.close()
        timer = null
        running?.cancelled = true
        running = null
        placed = emptyList()
        editor.overlay(DIAGNOSTICS_LAYER, emptyList(), true)
    }
}
