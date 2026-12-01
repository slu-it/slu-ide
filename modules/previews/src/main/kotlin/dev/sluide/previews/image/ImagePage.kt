package dev.sluide.previews.image

import dev.sluide.editors.preview.HtmlPage
import java.util.Base64

/**
 * A page showing one image on a checkered background, so that transparency shows. The image is an `<img>` with a
 * `data:` URI, so an SVG cannot run scripts. The page brings the previews' script: `sluide.setDark`, and as a
 * `zoomable` page the zoom (`sluide.setZoom`, [dev.sluide.editors.preview.ZoomControls]): fitted to the view or
 * at a fixed scale, a click switching between fitted and 100%.
 */
internal object ImagePage {
    private val stylesheet = HtmlPage.resource("/dev/sluide/previews/image/image-page.css")
    private val script = HtmlPage.resource("/dev/sluide/editors/preview/preview.js")

    fun render(
        bytes: ByteArray,
        type: String,
        dark: Boolean,
    ): String =
        HtmlPage.render(dark, listOf(stylesheet), listOf(script), listOf("zoomable")) {
            append("<img alt=\"\" src=\"data:").append(type).append(";base64,")
            append(Base64.getEncoder().encodeToString(bytes)).append("\">")
        }
}
