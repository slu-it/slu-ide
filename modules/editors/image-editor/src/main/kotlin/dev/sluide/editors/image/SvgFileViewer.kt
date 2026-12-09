package dev.sluide.editors.image

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.PngSize
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.loadPage
import dev.sluide.textediting.CommentSyntax
import javafx.scene.web.WebEngine
import org.jsoup.Jsoup
import org.springframework.stereotype.Component
import java.nio.file.Path

/** Shows SVG images (`.svg`) as highlighted XML beside the rendered image ([ImagePage]); the image comes first. */
@Component
class SvgFileViewer : PreviewFileViewer(setOf("svg"), CoreHighlighters.xml, SvgPreview, CommentSyntax.XML)

/** The SVG as an image, so that its scripts never run; exported as PNG at 100, 200 and 300% ([SvgPngExport]). */
internal object SvgPreview : Preview {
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
        val html = ImagePage.render(text.toByteArray(), "image/svg+xml", dark)
        // RELOAD loads the html whole: the frame names the format, the body is the page's. A text that is not
        // well-formed gives the same page, with the problem: the view keeps its last valid page.
        return BuiltPage(html, "svg", Jsoup.parse(html).body().html(), SvgSyntax.problem(text))
    }

    override val defaultMode get() = PreviewMode.PREVIEW

    override val zooms get() = true

    override val exports by lazy { listOf(1, 2, 3).map { SvgPngExport(PngSize.Scale(it)) } + CustomSvgPngExport() }
}
