package dev.sluide.editors.preview

import javafx.scene.web.WebEngine
import org.jsoup.Jsoup
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.IOException
import java.time.Duration
import java.util.UUID

/** Draws a [FigureContent] as the pixels to copy; blocking, never on the FX thread. */
internal fun interface FigureRasterizer {
    @Throws(IOException::class)
    fun rasterize(figure: FigureContent): BufferedImage
}

/** The page colour of `preview.css`, which a copied drawing or SVG stands on. */
internal fun figureBackground(dark: Boolean): Color = if (dark) Color(0x2b2b2b) else Color.WHITE

/**
 * Draws with the preview's WebKit ([ElementRasterizer]): a bitmap at its natural size and transparent where it is, an
 * SVG image or a drawing at the [copyScale] on the page's colour. Fails as [ElementRasterizer] does, if there is no
 * figure, if it does not load or if a bitmap is over the limits.
 *
 * The page runs no script of the figure: an image runs none anyway, and a drawing, which is part of the page so that
 * its images are loaded before it is drawn, stands under a policy that allows no script.
 */
internal class WebViewFigureRasterizer(
    timeout: Duration = Duration.ofSeconds(30),
    tile: Int = ElementRasterizer.TILE,
) : FigureRasterizer {
    private val elements = ElementRasterizer(timeout, tile, unsizedLoad = true)

    override fun rasterize(figure: FigureContent): BufferedImage {
        val background = if (figure.kind == FigureKind.BITMAP) null else figureBackground(figure.dark)
        return if (figure.kind == FigureKind.DRAWING) {
            elements.draw(drawingPage(figure.dark, figure.html), background) { engine ->
                pixels(drawingSize(engine), figure.kind)
            }
        } else {
            val image = Jsoup.parseBodyFragment(figure.html).selectFirst("img") ?: throw IOException(NOTHING)
            elements.draw(imagePage(image.attr("src")), background) { engine ->
                pixels(naturalSize(engine), figure.kind)
            }
        }
    }

    /**
     * The image's natural size; an image that did not load has none. The page is loaded in a view without a size
     * ([ElementRasterizer]'s `unsizedLoad`), so that an SVG without a size of its own has its view box's, as an export
     * of it has, and not the width of a view that may or may not be laid out yet.
     */
    private fun naturalSize(engine: WebEngine): Pair<Double, Double> {
        val size =
            engine.executeScript(
                "var image = document.getElementById('svg'); image.naturalWidth + ' ' + image.naturalHeight",
            ) as String
        return parseSize(size, "the image could not be loaded")
    }

    /**
     * The drawing's size at 100%, as `naturalSize` in `preview.js` takes it; marks it as the element that fills the
     * page's `svg`. One without a view box gets that size as its view box, so that its content is enlarged with it.
     */
    private fun drawingSize(engine: WebEngine): Pair<Double, Double> {
        val size =
            engine.executeScript(
                """
                (function () {
                    var drawing = document.getElementById('svg').querySelector('svg');
                    if (!drawing) return '';
                    var box = drawing.viewBox && drawing.viewBox.baseVal;
                    var drawn = drawing.getBoundingClientRect();
                    var width = parseFloat(drawing.style.maxWidth) || (box && box.width) || drawn.width;
                    var height = box && box.width ? width * box.height / box.width : drawn.height;
                    if (!(box && box.width)) drawing.setAttribute('viewBox', '0 0 ' + width + ' ' + height);
                    drawing.setAttribute('data-figure-drawing', '');
                    return width + ' ' + height;
                })()
                """.trimIndent(),
            ) as String
        return parseSize(size, NOTHING)
    }

    private fun parseSize(
        size: String,
        otherwise: String,
    ): Pair<Double, Double> {
        val sides = size.split(' ').mapNotNull { it.toDoubleOrNull() }
        if (sides.size != 2 || sides.any { !(it > 0) }) throw IOException(otherwise)
        return sides[0] to sides[1]
    }

    /** The size in pixels to copy a figure of [size] at. */
    private fun pixels(
        size: Pair<Double, Double>,
        kind: FigureKind,
    ): Pair<Int, Int> {
        val (width, height) = size
        val scale =
            copyScale(width, height, kind)
                ?: pixelSize(width, height, 1.0).let { (w, h) -> throw IOException("too large ($w × $h px)") }
        return pixelSize(width, height, scale).let { (w, h) -> w.toInt() to h.toInt() }
    }

    private companion object {
        const val NOTHING = "nothing to copy"

        fun imagePage(src: String) =
            page(
                dark = false,
                styles =
                    "html, body { margin: 0; overflow: hidden; background: transparent; } " +
                        "img { display: block; position: absolute; left: 0; top: 0; }",
                body = "<img id=\"svg\" alt=\"\" src=\"${HtmlPage.escape(src)}\">",
            )

        /**
         * The page of a drawing: `preview.css`, so that its labels look as in the document, without the page's margins
         * and colour. The element `svg` takes the size asked for and the drawing fills it, whatever wraps it: a
         * wrapper has no box of its own, only what its content inherits from it. The element around the drawing has a
         * name of its own each time, so that nothing in [html] can end it.
         */
        fun drawingPage(
            dark: Boolean,
            html: String,
        ): String {
            val holder = "figure-${UUID.randomUUID()}"
            return page(
                dark,
                styles =
                    PreviewPage.STYLESHEET.text() +
                        "\nhtml, body, body.dark { margin: 0; padding: 0; overflow: hidden; " +
                        "background: transparent; }" +
                        "\n#svg { position: absolute; left: 0; top: 0; }" +
                        "\n#svg :has([data-figure-drawing]) { display: contents !important; }" +
                        "\n#svg [data-figure-drawing] { display: block; position: absolute; left: 0; top: 0; " +
                        "margin: 0; width: 100% !important; height: 100% !important; max-width: none !important; }",
                body = "<$holder id=\"svg\">$html</$holder>",
            )
        }

        fun page(
            dark: Boolean,
            styles: String,
            body: String,
        ): String {
            val classes = if (dark) " class=\"dark\"" else ""
            return "<!DOCTYPE html>\n<html>\n<head>\n<meta charset=\"utf-8\">\n" +
                "<meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'\">\n" +
                "<style>\n$styles\n</style>\n</head>\n<body$classes>\n$body\n</body>\n</html>\n"
        }
    }
}
