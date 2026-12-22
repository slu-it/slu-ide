package dev.sluide.pythontests.editor

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.pythoncommon.isRunnablePython
import dev.sluide.pythontests.PythonRunKind
import dev.sluide.pythontests.PythonRunnable
import dev.sluide.pythontests.pytestNames
import dev.sluide.pythontests.scanPython
import dev.sluide.testruns.editor.RunMarks
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** How long after the last change of the text it is scanned again. */
internal val SCAN_DELAY: Duration = 300.milliseconds

/** The runnables of [text], by the pytest config above [file]. Small disk IO. */
internal fun scanFile(
    file: Path,
    text: String,
): List<PythonRunnable> = scanPython(text, pytestNames(file))

/**
 * Keeps one editor's runnables and ▶ [marks] as the scan of its text says (ADR 0218): at once on attach, when the file
 * moves and after a save (the predicates need the file on disk, and the pytest config may have changed), and [delay]
 * after the last change of the text. TEST and CLASS show only if [appliesTo] the file, MAIN only if [runsScript] it; a
 * file that offers neither is not scanned. The file, the text and the predicates are read on the FX thread, the scan
 * runs on the window's [executor], and an answer that a newer scan overtook or that comes after [close] is dropped. A
 * shut down executor (the window ends) leaves everything as it is. FX thread.
 */
internal class PythonScans(
    private val editor: ExtensibleCodeEditor,
    private val appliesTo: (Path) -> Boolean,
    private val runsScript: (Path) -> Boolean,
    private val executor: ExecutorService,
    private val onFx: (() -> Unit) -> Unit,
    private val schedule: (Duration, () -> Unit) -> AutoCloseable,
    private val delay: Duration = SCAN_DELAY,
    private val scan: (Path, String) -> List<PythonRunnable> = ::scanFile,
) : AutoCloseable {
    val marks = RunMarks<PythonMark>()

    /** What shows now, of the file's runnables. */
    var runnables: List<PythonRunnable> = emptyList()
        private set

    /** The token of the scan whose answer counts. */
    private var asking: Any? = null
    private var pending: AutoCloseable? = null
    private var failureLogged = false

    // Declared last: subscribing to the file scans at once, which needs the fields above.
    private val changes = editor.onTextChange { changed() }
    private val saves = editor.onSaved { scanNow() }
    private val moves = editor.file.subscribe { _ -> scanNow() }

    private fun changed() {
        pending?.close()
        pending = schedule(delay, ::scanNow)
    }

    private fun scanNow() {
        pending?.close()
        if (executor.isShutdown) return
        val asked = Any()
        asking = asked
        val file = editor.file.value
        val python = isRunnablePython(file)
        val tests = python && appliesTo(file)
        val script = python && runsScript(file)

        fun offered(found: List<PythonRunnable>) = found.filter { if (it.kind == PythonRunKind.MAIN) script else tests }

        // At once: after a move, what the file no longer offers goes, and main gets the new name.
        show(file, offered(runnables))
        if (!tests && !script) return
        val text = editor.text
        executor.execute {
            val found = runCatching { scan(file, text) }
            onFx {
                if (asking === asked) {
                    found.fold({ show(file, offered(it)) }, { failed(file, it) })
                }
            }
        }
    }

    private fun show(
        file: Path,
        found: List<PythonRunnable>,
    ) {
        runnables = found
        marks.marks = playMarks(found, "${file.fileName}")
    }

    private fun failed(
        file: Path,
        error: Throwable,
    ) {
        if (failureLogged) return
        failureLogged = true
        log.log(System.Logger.Level.WARNING, "Scanning $file for tests failed; later errors are not logged", error)
    }

    override fun close() {
        asking = null
        pending?.close()
        changes.close()
        saves.close()
        moves.unsubscribe()
    }
}

private val log = System.getLogger(PythonScans::class.java.name)
