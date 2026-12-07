package dev.sluide.clipboardimages

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.imageio.ImageIO

/** A raw image from the clipboard: [argb] holds [width] x [height] non-premultiplied ARGB pixels, row by row. */
class ClipboardImage(
    val width: Int,
    val height: Int,
    val argb: IntArray,
)

/** The image on the clipboard could not be read; the message is meant for the user. */
class UnreadableClipboardImage : IOException("The clipboard image could not be read.")

/** [image] as PNG, lossless and with its transparency (ADR 0167); fails with an [IOException] if it cannot be encoded. */
fun pngBytes(image: ClipboardImage): ByteArray {
    val buffered = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
    buffered.setRGB(0, 0, image.width, image.height, image.argb, 0, image.width)
    val out = ByteArrayOutputStream()
    if (!ImageIO.write(buffered, "png", out)) throw IOException("No PNG writer is available.")
    return out.toByteArray()
}

private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

/** The name offered for pasted clipboard content, without extension: `pasted-` and the local time of [clock]. */
fun pastedBaseName(clock: Clock): String = "pasted-${STAMP.format(LocalDateTime.now(clock))}"

/** The name offered for a pasted image: [pastedBaseName] of [clock], then `.png`. */
fun defaultImageName(clock: Clock): String = "${pastedBaseName(clock)}.png"

/** [name] with `.png` appended unless it ends with it already, in any case (`shot.jpg` becomes `shot.jpg.png`). */
fun withPngExtension(name: String): String = if (name.endsWith(".png", ignoreCase = true)) name else "$name.png"
