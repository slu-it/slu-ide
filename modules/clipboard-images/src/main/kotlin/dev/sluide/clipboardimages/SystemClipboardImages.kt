package dev.sluide.clipboardimages

import javafx.scene.image.PixelFormat
import javafx.scene.input.Clipboard

/** The image on the system clipboard (ADR 0167, 0188, 0206); used on the JavaFX thread. */
object SystemClipboardImages {
    /** Whether the clipboard holds an image (which may still turn out unreadable), whatever else it holds. */
    fun hasImage(): Boolean = Clipboard.getSystemClipboard().hasImage()

    /** The pixels of the image on the clipboard; `null` if there is none; fails with [UnreadableClipboardImage]. */
    fun image(): ClipboardImage? {
        val clipboard = Clipboard.getSystemClipboard()
        if (!clipboard.hasImage()) return null
        val image = clipboard.image
        val width = image?.width?.toInt() ?: 0
        val height = image?.height?.toInt() ?: 0
        val reader = image?.pixelReader
        if (image == null || image.isError || width <= 0 || height <= 0 || reader == null) {
            throw UnreadableClipboardImage()
        }
        val argb = IntArray(width * height)
        reader.getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), argb, 0, width)
        return ClipboardImage(width, height, argb)
    }
}
