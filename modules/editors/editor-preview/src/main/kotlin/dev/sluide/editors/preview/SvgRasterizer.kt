package dev.sluide.editors.preview

import javafx.scene.web.WebEngine
import java.awt.image.BufferedImage
import java.io.IOException
import java.time.Duration
import java.util.Base64

/** Draws an SVG as pixels at [size]; blocking, never on the FX thread. */
fun interface SvgRasterizer {
    @Throws(IOException::class)
    fun rasterize(
        svg: ByteArray,
        size: PngSize,
    ): BufferedImage
}

/** Reads the natural size of an SVG (its preview's 100%); blocking, never on the FX thread. */
fun interface SvgMeasurer {
    @Throws(IOException::class)
    fun measure(svg: ByteArray): Pair<Int, Int>
}

/**
 * Draws with the preview's WebKit ([ElementRasterizer]): the SVG is an `<img>` (so its scripts never run), laid out
 * at the [PngSize] (relative to `naturalWidth` × `naturalHeight`, the preview's 100%), so that the vector stays sharp,
 * and snapshotted on a transparent background.
 * Fails as [ElementRasterizer] does, if the text is not an SVG image, or if a side would exceed [MAX_SIDE]
 * pixels or the image [MAX_PIXELS] pixels.
 * It also [measure]s an SVG: the same view loads the page and only reads the natural size, without drawing.
 */
class WebViewSvgRasterizer(
    timeout: Duration = Duration.ofSeconds(30),
    tile: Int = ElementRasterizer.TILE,
) : SvgRasterizer,
    SvgMeasurer {
    private val elements = ElementRasterizer(timeout, tile)

    override fun rasterize(
        svg: ByteArray,
        size: PngSize,
    ): BufferedImage =
        elements.draw(page(svg)) { engine ->
            val (naturalWidth, naturalHeight) = naturalSize(engine)
            checkedSize(naturalWidth, naturalHeight, size)
        }

    override fun measure(svg: ByteArray): Pair<Int, Int> =
        elements.read(page(svg)) { engine ->
            val (naturalWidth, naturalHeight) = naturalSize(engine)
            if (naturalWidth <= 0 || naturalHeight <= 0) throw IOException("Not an SVG image")
            naturalWidth.toInt() to naturalHeight.toInt()
        }

    private fun naturalSize(engine: WebEngine) =
        listOf("naturalWidth", "naturalHeight").map {
            (engine.executeScript("document.getElementById('svg').$it") as? Number)?.toLong() ?: 0
        }

    companion object {
        /** The largest side of a drawing, in pixels. */
        const val MAX_SIDE = 8192

        /** The most pixels of a drawing: 32 Mi, 128 MiB as the image. */
        const val MAX_PIXELS = 1L shl 25

        private const val STYLE =
            "html, body { margin: 0; overflow: hidden; background: transparent; } " +
                "img { display: block; position: absolute; left: 0; top: 0; }"

        /** The page with the SVG as a `data:` image. */
        private fun page(svg: ByteArray) =
            HtmlPage.render(dark = false, styles = listOf(STYLE), scripts = emptyList()) {
                append("<img id=\"svg\" alt=\"\" src=\"data:image/svg+xml;base64,")
                append(Base64.getEncoder().encodeToString(svg)).append("\">")
            }
    }
}

/** Whether [width] × [height] px exceeds [WebViewSvgRasterizer.MAX_SIDE] on a side or [WebViewSvgRasterizer.MAX_PIXELS]. */
internal fun exceedsLimits(
    width: Long,
    height: Long,
): Boolean =
    width > WebViewSvgRasterizer.MAX_SIDE ||
        height > WebViewSvgRasterizer.MAX_SIDE ||
        width * height > WebViewSvgRasterizer.MAX_PIXELS

/**
 * The size in pixels of an image of [naturalWidth] × [naturalHeight] drawn at [size].
 *
 * @throws IOException if the image has no size (WebKit could not decode it) or is larger than
 *   [WebViewSvgRasterizer.MAX_SIDE] on a side or [WebViewSvgRasterizer.MAX_PIXELS] in all
 */
internal fun checkedSize(
    naturalWidth: Long,
    naturalHeight: Long,
    size: PngSize,
): Pair<Int, Int> {
    if (naturalWidth <= 0 || naturalHeight <= 0) throw IOException("Not an SVG image")
    val (width, height) = size.pixels(naturalWidth, naturalHeight)
    if (exceedsLimits(width, height)) {
        val at = (size as? PngSize.Scale)?.let { " at ${it.factor * 100}%" }.orEmpty()
        throw IOException("Too large$at: $width × $height px")
    }
    return width.toInt() to height.toInt()
}
