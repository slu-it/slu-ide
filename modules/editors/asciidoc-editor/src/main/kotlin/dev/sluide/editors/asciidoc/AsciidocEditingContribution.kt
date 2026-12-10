package dev.sluide.editors.asciidoc

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.asciidoc.checks.AsciidocDiagnostics
import dev.sluide.editors.asciidoc.editing.AsciidocEditingExtension
import dev.sluide.editors.asciidoc.editing.AsciidocEditingParts
import dev.sluide.editors.asciidoc.editing.AsciidocLinkSyntax
import dev.sluide.editors.asciidoc.editing.AsciidocListKeys
import dev.sluide.editors.asciidoc.editing.AsciidocWordCounter
import dev.sluide.editors.asciidoc.editing.isAsciidocSource
import dev.sluide.editors.asciidoc.editing.links.AsciidocLinkCompletionSource
import dev.sluide.editors.asciidoc.editing.tables.AsciidocTableFormatSource
import dev.sluide.editors.asciidoc.editing.tables.AsciidocTableKeys
import dev.sluide.editors.asciidoc.editing.tables.showAsciidocInsertTablePopup
import dev.sluide.editors.asciidoc.editing.tables.tableMenuItems
import dev.sluide.editors.asciidoc.engine.AsciidocConversions
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.editors.markupediting.ImageEditorExtension
import dev.sluide.editors.markupediting.ImageSupport
import dev.sluide.editors.markupediting.WordCountExtension
import dev.sluide.projectdata.ProjectDataStore
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Path
import java.util.concurrent.ExecutorService

/**
 * The editing helpers of AsciiDoc sources in one window (ADR 0212): the formatting toolbar, the Format and Insert
 * menus, the keys and the paste of a URL over a selection, added to the window's code editors as an extension
 * ([dev.sluide.editors.asciidoc.editing.AsciidocEditingExtension]) that applies to `.adoc` and `.asciidoc` files. Added
 * to the window's intelligence as a contribution (ADR 0145 amendment). Later packages add their parts in
 * [asciidocEditingParts] and their extensions and sources in [contribute], one line each (`handles += addXSource(...)`
 * for a source: the returned handle closes them in reverse order).
 */
@Component
@Scope("window")
class AsciidocEditingContribution internal constructor(
    private val projectData: ProjectDataStore,
    private val backgroundTasks: BackgroundTasks,
    private val engine: AsciidocConversions,
) : IntelligenceContribution {
    /**
     * What [contribute] does, over the calls it makes of its window ([IntelligenceWindow.addEditorExtension], the code
     * intelligence's `addFormatSource`, `addCompletionSource` and `addDiagnosticsSource`,
     * [IntelligenceWindow.projectFolder]), so that a test can record them: a window's code intelligence cannot be
     * built outside its module. The handle ends the sources the contribution added and shuts the image threads
     * ([executor] makes them) down; the extensions' handles end with each editor.
     */
    @Suppress("UNUSED_PARAMETER") // The sources are for the packages that add them (ADR 0212).
    internal fun contribute(
        addEditorExtension: (CodeEditorExtension) -> Unit,
        addFormatSource: (appliesTo: (Path) -> Boolean, source: FormatSource) -> AutoCloseable,
        addCompletionSource: (appliesTo: (Path) -> Boolean, source: CompletionSource) -> AutoCloseable,
        addDiagnosticsSource: (appliesTo: (Path) -> Boolean, name: String, source: DiagnosticsSource) -> AutoCloseable,
        projectFolder: () -> Path?,
        executor: (name: String) -> ExecutorService = NamedThreads::single,
    ): AutoCloseable {
        val handles = mutableListOf<AutoCloseable>()
        val scans = executor("asciidoc-image-scans")
        handles += AutoCloseable { scans.shutdown() }
        val saves = executor("asciidoc-image-saves")
        handles += AutoCloseable { saves.shutdown() }
        val images = ImageSupport(projectFolder, projectData, backgroundTasks, scans, saves)
        addEditorExtension(AsciidocEditingExtension(asciidocEditingParts(images)))
        val appliesTo: (Path) -> Boolean = ::isAsciidocPath
        addEditorExtension(ImageEditorExtension(images, appliesTo, AsciidocLinkSyntax))
        addEditorExtension(WordCountExtension(appliesTo, AsciidocWordCounter, "asciidoc-word-count"))
        handles += addFormatSource(appliesTo, AsciidocTableFormatSource)
        handles += addCompletionSource(::isAsciidocPath, AsciidocLinkCompletionSource(engine, projectFolder))
        handles += addDiagnosticsSource(::isAsciidocPath, "AsciiDoc", AsciidocDiagnostics(engine, projectFolder))
        return AutoCloseable { handles.closeReversed() }
    }

    override fun contribute(window: IntelligenceWindow): AutoCloseable =
        contribute(
            window.addEditorExtension,
            window.intelligence::addFormatSource,
            window.intelligence::addCompletionSource,
            window.intelligence::addDiagnosticsSource,
            window.projectFolder,
        )
}

/** Whether [path] is an AsciiDoc file: the extensions of the window that apply to `.adoc` and `.asciidoc` files. */
private fun isAsciidocPath(path: Path): Boolean = isAsciidocSource(path.fileName?.toString())

/** What the other packages add to the editing helpers (ADR 0212): their keys, hooks and menu items, one line each. */
internal fun asciidocEditingParts(images: ImageSupport? = null): AsciidocEditingParts =
    AsciidocEditingParts(
        listKeys = AsciidocListKeys,
        insertImage = images?.let { it::insertImage },
        insertItems = images?.let { it::insertItems } ?: { emptyList() },
        tableKeys = AsciidocTableKeys,
        insertTable = ::showAsciidocInsertTablePopup,
        extraMenuItems = ::tableMenuItems,
    )

/** Closes [this] from the last added to the first. */
internal fun List<AutoCloseable>.closeReversed() = asReversed().forEach(AutoCloseable::close)
