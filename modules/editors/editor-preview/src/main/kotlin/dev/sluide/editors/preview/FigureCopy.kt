package dev.sluide.editors.preview

import dev.sluide.backgroundtasks.NamedThreads
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.css.PseudoClass
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.Tooltip
import javafx.scene.image.Image
import javafx.scene.image.PixelFormat
import javafx.scene.image.WritableImage
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import javafx.scene.layout.HBox
import javafx.util.Duration
import org.kordamp.ikonli.javafx.FontIcon
import org.kordamp.ikonli.materialdesign2.MaterialDesignC
import java.awt.image.BufferedImage
import java.io.IOException
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

private val log = System.getLogger(FigureCopyControls::class.java.name)

/** The scale a drawing or SVG is copied at, if it fits the limits there. */
private const val COPY_SCALE = 2.0

/** By how much a scale is lowered while the rounded pixels are over the limits. */
private const val SHRINK = 0.9999

/** The pixels of a drawing of [width] × [height] at [scale]: rounded, at least one a side. */
internal fun pixelSize(
    width: Double,
    height: Double,
    scale: Double,
): Pair<Long, Long> = (width * scale).roundToLong().coerceAtLeast(1) to (height * scale).roundToLong().coerceAtLeast(1)

/** The scale to copy at: 1 for a bitmap, else 2 or the largest that stays within the limits; null: a bitmap over them. */
internal fun copyScale(
    width: Double,
    height: Double,
    kind: FigureKind,
): Double? {
    fun fits(scale: Double) = pixelSize(width, height, scale).let { (w, h) -> !exceedsLimits(w, h) }
    if (kind == FigureKind.BITMAP) return 1.0.takeIf(::fits)
    val side = WebViewSvgRasterizer.MAX_SIDE
    var scale =
        minOf(COPY_SCALE, side / width, min(side / height, sqrt(WebViewSvgRasterizer.MAX_PIXELS / width / height)))
    // Rounding to whole pixels can go over the limit that the scale meets exactly.
    while (!fits(scale)) scale *= SHRINK
    return scale
}

internal fun copyImageToSystemClipboard(image: Image) {
    Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putImage(image) })
}

/**
 * Copy Image of a figure: a [node] with an icon button and a short message beside it. A click takes what [content]
 * returns, draws it with the [rasterizer] on a background thread and puts the image on the [clipboard], then shows
 * "Copied", or leaves the clipboard alone and shows "Not copied: <reason>"; the message goes away after
 * [MESSAGE_SECONDS] seconds. The button is disabled while a copy runs, and a second one is ignored. A copy goes on when
 * its view closes, and one of another view can start meanwhile: of those that succeed the one asked for last stays on
 * the clipboard, whichever ends first, and an earlier one that ends after it says nothing. The key is the view's to
 * handle; the tooltip names it.
 *
 * Everything runs on the FX thread.
 */
internal class FigureCopyControls(
    private val content: () -> FigureContent?,
    private val rasterizer: FigureRasterizer = WebViewFigureRasterizer(),
    private val clipboard: (Image) -> Unit = ::copyImageToSystemClipboard,
) {
    private val icon = FontIcon(MaterialDesignC.CONTENT_COPY)

    val button =
        Button(null, icon).apply {
            styleClass += listOf("fold-button", "preview-copy-image")
            isFocusTraversable = false
            tooltip = Tooltip("Copy Image (${KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN).displayText})")
            setOnAction { copy() }
        }

    val message =
        Label().apply {
            styleClass += "preview-copy-message"
            visibleProperty().bind(textProperty().isNotEmpty)
            managedProperty().bind(visibleProperty())
        }

    /** Takes the message away when it ends. */
    val pause =
        PauseTransition(Duration.seconds(MESSAGE_SECONDS.toDouble())).apply { setOnFinished { removeMessage() } }

    val node: Node = HBox(button, message).apply { alignment = Pos.CENTER_LEFT }

    private var running = false

    /** Counts the [clear] calls: a copy that one came after says nothing. */
    private var cleared = 0

    /** Copies the figure shown now, or says why it cannot. */
    fun copy() {
        if (running) return
        removeMessage()
        val figure = content() ?: return failed("nothing to copy")
        running = true
        button.isDisable = true
        val clearedBefore = cleared
        val number = ++lastAsked
        NamedThreads.virtual("sluide-copy-image") {
            val drawn = runCatching { rasterizer.rasterize(figure).toFxImage() }
            Platform.runLater { finish(drawn, clearedBefore, number) }
        }
    }

    /** Takes the message away; a running copy still reaches the clipboard, but is not told about. */
    fun clear() {
        cleared++
        removeMessage()
    }

    private fun finish(
        drawn: Result<Image>,
        clearedBefore: Int,
        number: Long,
    ) {
        running = false
        button.isDisable = false
        if (drawn.isSuccess && number < lastCopied) return
        val copied = drawn.mapCatching(clipboard).onSuccess { lastCopied = number }
        copied.exceptionOrNull()?.let { error ->
            val level = if (error is IOException) System.Logger.Level.WARNING else System.Logger.Level.ERROR
            log.log(level, "Copying the image failed", error)
        }
        if (clearedBefore != cleared) return
        copied.fold({ show("Copied", MaterialDesignC.CHECK, false) }) { error ->
            failed(error.message ?: error.javaClass.simpleName)
        }
    }

    private fun failed(reason: String) = show("Not copied: $reason", MaterialDesignC.CONTENT_COPY, true)

    private fun removeMessage() {
        pause.stop()
        message.text = ""
        message.tooltip = null
        message.pseudoClassStateChanged(ERROR, false)
        icon.iconCode = MaterialDesignC.CONTENT_COPY
    }

    private fun show(
        text: String,
        ikon: MaterialDesignC,
        failed: Boolean,
    ) {
        message.text = text
        message.tooltip = Tooltip(text)
        message.pseudoClassStateChanged(ERROR, failed)
        icon.iconCode = ikon
        pause.playFromStart()
    }

    /** This image as JavaFX shows it, its pixels copied: there is no `javafx.swing`. */
    private fun BufferedImage.toFxImage(): Image {
        val image = WritableImage(width, height)
        val pixels = getRGB(0, 0, width, height, null, 0, width)
        image.pixelWriter.setPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width)
        return image
    }

    private companion object {
        const val MESSAGE_SECONDS = 3
        val ERROR: PseudoClass = PseudoClass.getPseudoClass("error")

        /** The number of the copy asked for last, in any view: there is one clipboard. FX thread. */
        private var lastAsked = 0L

        /** The number of the copy on the clipboard, if nothing else has been put there since. FX thread. */
        private var lastCopied = 0L
    }
}
