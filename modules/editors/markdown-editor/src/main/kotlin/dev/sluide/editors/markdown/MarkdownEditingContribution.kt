package dev.sluide.editors.markdown

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.editors.markdown.editing.MarkdownEditingExtension
import dev.sluide.editors.markdown.editing.MarkdownEditingParts
import dev.sluide.editors.markdown.editing.images.FxImageDialogs
import dev.sluide.editors.markdown.editing.images.ImageEditorExtension
import dev.sluide.editors.markdown.editing.images.ImageSupport
import dev.sluide.editors.markdown.editing.images.RememberedImageFolder
import dev.sluide.editors.markdown.editing.images.TaskBackground
import dev.sluide.editors.markdown.editing.isMarkdownSource
import dev.sluide.editors.markdown.editing.links.MarkdownLinkCompletionSource
import dev.sluide.projectdata.ProjectDataStore
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The editing helpers of Markdown sources in one window (ADR 0206): the formatting toolbar, the Format menu, the keys,
 * the smart lists, links and the paste of a URL over a selection, added to the window's code editors as an extension
 * ([MarkdownEditingExtension]) that applies to `.md`, `.markdown` and `.mdx` files; the image chooser, the paste of a
 * clipboard image and file drops ([ImageSupport]); and the completion of link destinations
 * ([MarkdownLinkCompletionSource]). Added to the window's intelligence as a contribution (ADR 0145 amendment).
 */
@Component
@Scope("window")
class MarkdownEditingContribution(
    private val projectData: ProjectDataStore,
    private val backgroundTasks: BackgroundTasks,
) : IntelligenceContribution {
    override fun contribute(window: IntelligenceWindow): AutoCloseable {
        val scans = NamedThreads.single("markdown-image-scans")
        val saves = NamedThreads.single("markdown-image-saves")
        val images =
            ImageSupport(
                window.projectFolder,
                RememberedImageFolder(projectData),
                FxImageDialogs(),
                TaskBackground(backgroundTasks, scans),
                saves = TaskBackground(backgroundTasks, saves),
            )
        window.addEditorExtension(
            MarkdownEditingExtension(
                MarkdownEditingParts(insertImage = images::insertImage, insertItems = images::insertItems),
            ),
        )
        window.addEditorExtension(ImageEditorExtension(images))
        val completion =
            window.intelligence.addCompletionSource(
                { isMarkdownSource(it.fileName?.toString()) },
                MarkdownLinkCompletionSource(window.projectFolder),
            )
        return AutoCloseable {
            completion.close()
            scans.shutdown()
            saves.shutdown()
        }
    }
}
