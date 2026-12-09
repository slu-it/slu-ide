package dev.sluide.editors.html

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.preview.LinkTarget
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.editors.preview.containsEmoji
import dev.sluide.editors.preview.resolveLink
import dev.sluide.textediting.CommentSyntax
import javafx.scene.web.WebEngine
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * Shows HTML files (`.html`, `.htm`, `.xhtml`) as highlighted source beside the page itself, served with the files of
 * its project ([PreviewServer]) so that its relative styles, images and scripts work. Its scripts only run when allowed
 * in the toolbar, and then reach no files outside the project, nor hidden ones (ADRs 0017 and 0018).
 */
@Component
class HtmlFileViewer :
    PreviewFileViewer(setOf("html", "htm", "xhtml"), CoreHighlighters.html, HtmlPreview(), CommentSyntax.XML) {
    /** A preview per view: it owns the unsaved text its page is served with ([PreviewServer.override]). */
    override fun newPreview(): Preview = HtmlPreview()
}

/**
 * The HTML file itself, as the author styled it; links leave it and are opened elsewhere by the view. One per view: the
 * text it shows, the editor's while live, is what the preview server answers for the page ([PreviewServer.override])
 * until the view is disposed. Two views of the same file: the last load wins, and the one disposed first takes the text
 * with it unless the other loaded last.
 */
internal class HtmlPreview : Preview {
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) {
        val url = PreviewServer.url(root, file)
        PreviewServer.show(file, this, text)
        engine.load(url.toString())
    }

    override fun wipe() = PreviewServer.dropOverrides(this)

    override fun detach() {
        PreviewServer.dropOverrides(this)
    }

    override val liveUpdate get() = LiveUpdate.LOAD

    override fun limitation(text: String) = EMOJI_LIMITATION.takeIf { containsEmoji(text) }

    override val usesRoot get() = true

    override fun root(
        file: Path,
        projectFolder: Path?,
    ) = PreviewServer.rootFor(projectFolder, file)

    override val hasOwnScript get() = false

    override val offersScripts get() = true

    /** The file itself, at any anchor (`#part`), but without a query: a page reloading itself with one would loop. */
    override fun isOwnPage(
        location: String?,
        file: Path,
    ): Boolean {
        if (location == null || location.substringBefore('#').contains('?')) return false
        val served = PreviewServer.fileFor(location) ?: return false
        return try {
            Files.isSameFile(served, file)
        } catch (_: IOException) {
            false
        }
    }

    /** Pages on the server stand for their files; other links lead where they would from the file on disk. */
    override fun linkTarget(
        href: String,
        file: Path,
    ): LinkTarget? = PreviewServer.fileFor(href)?.let(LinkTarget::File) ?: resolveLink(href, file.parent)

    companion object {
        const val EMOJI_LIMITATION =
            "Emoji may not display correctly in this HTML preview: a known limitation of JavaFX's web view."
    }
}
