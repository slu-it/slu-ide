package dev.sluide.previews.image

import dev.sluide.previews.preview.HtmlPage
import java.util.Base64

/** Media types of the image files the previews show, by lower-case extension. */
internal val imageTypes =
    mapOf(
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "svg" to "image/svg+xml",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
        "ico" to "image/x-icon",
    )

/**
 * A page showing one image on a checkered background, so that transparency shows. The image is an `<img>` with a
 * `data:` URI, so an SVG cannot run scripts. The page brings the previews' script: `sluide.setDark`, and as a
 * `zoomable` page the zoom (`sluide.setZoom`, [dev.sluide.previews.preview.ZoomControls]): fitted to the view or
 * at a fixed scale, a click switching between fitted and 100%.
 */
internal object ImagePage {
    private val stylesheet = HtmlPage.resource("/dev/sluide/previews/image/image-page.css")
    private val script = HtmlPage.resource("/dev/sluide/previews/preview.js")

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
