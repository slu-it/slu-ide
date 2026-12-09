package dev.sluide.editors.pem

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.readTextSample
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.loadPage
import dev.sluide.textediting.CommentSyntax
import javafx.scene.web.WebEngine
import org.jsoup.Jsoup
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension

/**
 * Shows PEM files (`.pem`, `.crt`, `.cer`, `.key`) as the details of their certificates and keys ([PemRenderer])
 * beside the highlighted text; the details come first. Only files with a `-----BEGIN ` in their first 8 KiB: a
 * binary (DER) certificate is no text file, and a `.key` without PEM text opens as plain text.
 */
@Component
class PemFileViewer : PreviewFileViewer(PEM_EXTENSIONS, CoreHighlighters.pem, PemPreview, CommentSyntax.NONE) {
    override fun canOpen(file: Path): Boolean =
        file.extension.lowercase() in PEM_EXTENSIONS &&
            Files.isReadable(file) &&
            readTextSample(file)?.let { "-----BEGIN " in String(it, Charsets.UTF_8) } == true
}

private val PEM_EXTENSIONS = setOf("pem", "crt", "cer", "key")

/** The details page, no scroll sync (blocks are no lines). */
internal object PemPreview : Preview {
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(build(text, file, dark, root, null).html)

    override val liveUpdate get() = LiveUpdate.RELOAD

    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ): BuiltPage {
        val html = PemRenderer.render(text, dark)
        // RELOAD loads the html whole: the frame names the format, the body is the page's.
        return BuiltPage(html, "pem", Jsoup.parse(html).body().html())
    }

    override val defaultMode get() = PreviewMode.PREVIEW
}
