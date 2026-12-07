package dev.sluide.editors.markdown

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.intelligence.CompletionSource
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.editors.markdown.checks.MarkdownLinkDiagnostics
import dev.sluide.editors.markdown.checks.WordCountExtension
import dev.sluide.editors.markdown.editing.MarkdownEditingExtension
import dev.sluide.editors.markdown.editing.MarkdownEditingParts
import dev.sluide.editors.markdown.editing.images.FxImageDialogs
import dev.sluide.editors.markdown.editing.images.ImageEditorExtension
import dev.sluide.editors.markdown.editing.images.ImageSupport
import dev.sluide.editors.markdown.editing.images.RememberedImageFolder
import dev.sluide.editors.markdown.editing.images.TaskBackground
import dev.sluide.editors.markdown.editing.isMarkdownSource
import dev.sluide.editors.markdown.editing.links.MarkdownLinkCompletionSource
import dev.sluide.editors.markdown.tables.ui.MarkdownTableFormatSource
import dev.sluide.editors.markdown.tables.ui.MarkdownTableKeys
import dev.sluide.editors.markdown.tables.ui.showInsertTablePopup
import dev.sluide.editors.markdown.tables.ui.tableMenuItems
import dev.sluide.projectdata.ProjectDataStore
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * The editing helpers of Markdown sources in one window (ADR 0206): the formatting toolbar, the Format menu, the keys,
 * the smart lists, links and the paste of a URL over a selection, the table keys, Insert Table and the Table menu, added
 * to the window's code editors as an extension ([MarkdownEditingExtension]) that applies to `.md`, `.markdown` and
 * `.mdx` files; the image chooser, the paste of a clipboard image and file drops ([ImageSupport]); Reformat, which
 * aligns the tables ([MarkdownTableFormatSource]); and the completion of link destinations
 * ([MarkdownLinkCompletionSource]); the broken-link warnings ([MarkdownLinkDiagnostics]) and the word count status item
 * ([WordCountExtension]). Added to the window's intelligence as a contribution (ADR 0145 amendment).
 */
@Component
@Scope("window")
class MarkdownEditingContribution(
    private val projectData: ProjectDataStore,
    private val backgroundTasks: BackgroundTasks,
) : IntelligenceContribution {
    /**
     * What [contribute] does, over the calls it makes of its window ([IntelligenceWindow.addEditorExtension], the code
     * intelligence's `addFormatSource`, `addCompletionSource` and `addDiagnosticsSource`,
     * [IntelligenceWindow.projectFolder]), so that a test can record them: a window's code intelligence cannot be
     * built outside its module. The handle ends the sources and the image threads; the extensions' handles end with
     * each editor.
     */
    internal fun contribute(
        addEditorExtension: (CodeEditorExtension) -> Unit,
        addFormatSource: (appliesTo: (Path) -> Boolean, source: FormatSource) -> AutoCloseable,
        addCompletionSource: (appliesTo: (Path) -> Boolean, source: CompletionSource) -> AutoCloseable,
        addDiagnosticsSource: (appliesTo: (Path) -> Boolean, name: String, source: DiagnosticsSource) -> AutoCloseable,
        projectFolder: () -> Path?,
    ): AutoCloseable {
        val scans = NamedThreads.single("markdown-image-scans")
        val saves = NamedThreads.single("markdown-image-saves")
        val images =
            ImageSupport(
                projectFolder,
                RememberedImageFolder(projectData),
                FxImageDialogs(),
                TaskBackground(backgroundTasks, scans),
                saves = TaskBackground(backgroundTasks, saves),
            )
        addEditorExtension(MarkdownEditingExtension(markdownEditingParts(images)))
        addEditorExtension(ImageEditorExtension(images))
        addEditorExtension(WordCountExtension())
        // Reformat File and Reformat Selection align the tables: context menu, Shortcut+Alt+L, Code menu (ADR 0198).
        val format = addFormatSource({ isMarkdownSource(it.toString()) }, MarkdownTableFormatSource)
        val completion =
            addCompletionSource({ isMarkdownSource(it.toString()) }, MarkdownLinkCompletionSource(projectFolder))
        // The broken-link warnings (ADR 0206).
        val diagnostics =
            addDiagnosticsSource(
                { isMarkdownSource(it.toString()) },
                "Markdown",
                MarkdownLinkDiagnostics(projectFolder),
            )
        return AutoCloseable {
            format.close()
            completion.close()
            diagnostics.close()
            scans.shutdown()
            saves.shutdown()
        }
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

/**
 * What the other packages add to the editing helpers (ADR 0206): the table keys, Insert Table and the Table menu, and
 * with [images] the image chooser and the Insert items of images.
 */
internal fun markdownEditingParts(images: ImageSupport? = null): MarkdownEditingParts =
    MarkdownEditingParts(
        tableKeys = MarkdownTableKeys,
        insertTable = ::showInsertTablePopup,
        insertImage = images?.let { it::insertImage },
        insertItems = images?.let { it::insertItems } ?: { emptyList() },
        extraMenuItems = ::tableMenuItems,
    )
