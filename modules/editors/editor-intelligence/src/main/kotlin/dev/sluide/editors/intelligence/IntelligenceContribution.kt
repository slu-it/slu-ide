package dev.sluide.editors.intelligence

import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.FileView
import java.nio.file.Path

/**
 * A window-scoped bean (`@Scope("window")`) that adds sources or editor extensions to its window's code intelligence
 * (ADR 0145 amendment): the window's wiring calls [contribute] once, when the window is built, and closes the returned
 * handle before the intelligence, when the window ends. Language-specific sources live in their modules this way.
 */
fun interface IntelligenceContribution {
    /** Adds to [window]; the handle ends what the contribution registered beyond the intelligence's own sources. */
    fun contribute(window: IntelligenceWindow): AutoCloseable
}

/**
 * What an [IntelligenceContribution] may use of its window. [projectFolder] may be called from any thread (diagnostics
 * sources run off the FX thread, and the schemas ask from their callers' threads); every other function runs on the FX
 * thread.
 */
class IntelligenceWindow(
    /** The window's code intelligence; sources added to it end with it. */
    val intelligence: CodeIntelligence,
    /** The window's project folder, none while no project is open. */
    val projectFolder: () -> Path?,
    /** The files open in the window's editors. */
    val openPaths: () -> List<Path>,
    /** Opens a file in the window's editor area. */
    val open: (Path) -> Unit,
    /** The view that shows a file in the window, none if no tab shows it. */
    val viewOf: (Path) -> FileView?,
    /**
     * Adds an editor extension to the window's code editors, after the intelligence's own. Only counts while
     * [IntelligenceContribution.contribute] runs: a later call throws an [IllegalStateException].
     */
    val addEditorExtension: (CodeEditorExtension) -> Unit,
)

/**
 * The [contributions] of one window, called once each in order as this is built: [window] makes the
 * [IntelligenceWindow] they get from the function that collects the editor extensions they add (refused once the
 * contributions ran). If one throws, the handles of the earlier ones are closed and the exception is rethrown.
 * [close] ends every handle in reverse order, also when one throws: the first exception is rethrown with the others
 * suppressed.
 */
class IntelligenceContributions(
    contributions: List<IntelligenceContribution>,
    window: ((CodeEditorExtension) -> Unit) -> IntelligenceWindow,
) : AutoCloseable {
    private val added = mutableListOf<CodeEditorExtension>()
    private var contributing = true

    /** The editor extensions the contributions added, in the order they added them. */
    val extensions: List<CodeEditorExtension> get() = added.toList()

    private val handles = mutableListOf<AutoCloseable>()

    init {
        val intelligenceWindow =
            window {
                check(contributing) { "addEditorExtension only counts while contribute runs" }
                added += it
            }
        try {
            contributions.forEach { handles += it.contribute(intelligenceWindow) }
        } catch (e: Throwable) {
            closeAll()?.let(e::addSuppressed)
            throw e
        } finally {
            contributing = false
        }
    }

    override fun close() {
        closeAll()?.let { throw it }
    }

    /** Closes every handle in reverse order; the first exception, with the later ones suppressed, or none. */
    private fun closeAll(): Throwable? {
        var first: Throwable? = null
        handles.asReversed().forEach { handle ->
            try {
                handle.close()
            } catch (e: Throwable) {
                val earlier = first
                if (earlier == null) first = e else earlier.addSuppressed(e)
            }
        }
        return first
    }
}
