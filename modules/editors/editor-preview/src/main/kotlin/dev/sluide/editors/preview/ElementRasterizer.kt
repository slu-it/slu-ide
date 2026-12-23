package dev.sluide.editors.preview

import javafx.animation.AnimationTimer
import javafx.application.Platform
import javafx.beans.value.ChangeListener
import javafx.concurrent.Worker
import javafx.scene.Group
import javafx.scene.SnapshotParameters
import javafx.scene.image.PixelFormat
import javafx.scene.image.WritableImage
import javafx.scene.layout.Pane
import javafx.scene.paint.Color
import javafx.scene.text.FontSmoothingType
import javafx.scene.web.WebEngine
import javafx.scene.web.WebView
import javafx.stage.PopupWindow
import javafx.stage.Window
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private val log = System.getLogger(ElementRasterizer::class.java.name)

/** The pulse of the last snapshot of a tile. */
internal const val MAX_PULSES = 20

/** What a snapshot of a tile tells: its [hash], to compare the next one with, and whether it is the one to take. */
internal class TileSnapshot(
    val hash: Int,
    val settled: Boolean,
)

/** The snapshot of the first [count] of [pixels] on the [pulses]th pulse, after one with the hash [previous]. */
internal fun tileSnapshot(
    pixels: IntArray,
    count: Int,
    previous: Int?,
    pulses: Int,
): TileSnapshot {
    var hash = 1
    var blank = true
    for (i in 0 until count) {
        hash = 31 * hash + pixels[i]
        blank = blank && pixels[i] ushr 24 == 0
    }
    return TileSnapshot(hash, settled = pulses >= MAX_PULSES || (hash == previous && !blank))
}

/**
 * Draws the element with id `svg` of a page with WebKit, in an offscreen [WebView]: laid out at the size asked for, so
 * that vectors stay sharp, and snapshotted on a transparent background. A WebView only paints while its window shows, so
 * during the call it sits in the root of the app's window, unseen: in a group that is not laid out, fully transparent,
 * ignores the mouse and is far outside the window. A snapshot draws the view without its parents, so the group's opacity
 * does not show in it. It is not a window of its own: on macOS with two displays of different scales, JavaFX's Metal
 * pipeline crashed natively creating the back buffer of a popup far off screen (ADR 0059).
 * The view and the snapshot are at most [tile] × [tile] pixels: the element is shifted under the view and drawn piece
 * by piece, so that large images need no large render textures.
 * With [unsizedLoad] the page loads in a view of no size, whatever the window has laid out by then.
 * A call blocks and is refused on the FX thread. It fails if no window shows whose root is a [Pane] or if the drawing is
 * not done within [timeout]; what reads the loaded page (on the FX thread) fails it with an [IOException] of its own.
 */
internal class ElementRasterizer(
    private val timeout: Duration,
    private val tile: Int = TILE,
    private val unsizedLoad: Boolean = false,
) {
    init {
        require(tile >= 1) { "Tile $tile" }
    }

    /**
     * Draws [page]'s element at the size in pixels that [size] reads from the loaded page, on [background], or
     * transparent where the element is. The page itself has to be transparent.
     */
    fun draw(
        page: String,
        background: java.awt.Color? = null,
        size: (WebEngine) -> Pair<Int, Int>,
    ): BufferedImage {
        val drawn =
            run(page) { engine -> size(engine).let { (width, height) -> Step.Draw(width, height) } } as BufferedImage
        return if (background == null) drawn else drawn.on(background)
    }

    /**
     * This image over [color]. Put under it afterwards: a view with a background of its own paints it before the
     * element, so that two snapshots of it could agree with nothing else painted.
     */
    private fun BufferedImage.on(color: java.awt.Color): BufferedImage {
        val result = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        result.createGraphics().apply {
            this.color = color
            fillRect(0, 0, width, height)
            drawImage(this@on, 0, 0, null)
            dispose()
        }
        return result
    }

    /** What [read] reads from the loaded [page], without drawing it. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> read(
        page: String,
        read: (WebEngine) -> T,
    ): T = run(page) { Step.Done(read(it)) } as T

    /** What to do with a loaded page: draw its element at a size, or end with a value. */
    private sealed interface Step {
        class Draw(
            val width: Int,
            val height: Int,
        ) : Step

        class Done(
            val value: Any,
        ) : Step
    }

    private fun run(
        page: String,
        step: (WebEngine) -> Step,
    ): Any {
        check(!Platform.isFxApplicationThread()) { "Rasterising blocks; not on the FX thread" }
        val session = Session(page, step, tile, unsizedLoad)
        Platform.runLater { session.failOnError(session::start) }
        try {
            return session.result.get(timeout.toMillis(), TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            throw IOException("Timed out")
        } catch (e: ExecutionException) {
            // Until here the result only fails with an IOException ([Session.fail]).
            throw e.cause as IOException
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Interrupted")
        } finally {
            // Here, so that a start that is still to come adds nothing, and a late snapshot is not taken.
            session.result.completeExceptionally(IllegalStateException("Ended"))
            Platform.runLater(session::close)
        }
    }

    /**
     * One call's view, on the FX thread: loads the [page], asks [step] what to do once it is loaded, sizes the view at a
     * [tile] of the element's size, and draws the element tile by tile, row by row: it shifts the image so that the tile is at the view's top left and snapshots the view from the [MIN_PULSES]th pulse after the shift on until two snapshots of
     * the tile agree (a paint can take more than one pulse), at the [MAX_PULSES]th at the latest (an animated SVG
     * never settles). A blank snapshot is not taken as settled, since the view is blank until its first paint: a
     * fully transparent tile takes [MAX_PULSES] pulses. The [result] is the image of the tiles' last snapshots.
     */
    private class Session(
        private val page: String,
        private val step: (WebEngine) -> Step,
        private val tile: Int,
        private val unsizedLoad: Boolean,
    ) {
        val result = CompletableFuture<Any>()
        private var webView: WebView? = null
        private var host: Group? = null
        private var timer: AnimationTimer? = null
        private val loaded =
            ChangeListener<Worker.State> { _, _, state ->
                when (state) {
                    Worker.State.SUCCEEDED -> failOnError(::draw)
                    Worker.State.FAILED, Worker.State.CANCELLED -> fail("Not loaded")
                    else -> Unit
                }
            }

        fun start() {
            if (result.isDone) return
            val windows = Window.getWindows().filter { it.isShowing && it !is PopupWindow && it.scene?.root is Pane }
            val owner =
                windows.firstOrNull { it.isFocused } ?: windows.firstOrNull() ?: return fail("No window to draw in")
            val webView =
                WebView().apply {
                    pageFill = Color.TRANSPARENT
                    // Subpixel smoothing would fringe text with colour on a transparent background.
                    fontSmoothingType = FontSmoothingType.GRAY
                    isFocusTraversable = false
                }
            if (unsizedLoad) webView.fixSize(0.0, 0.0)
            this.webView = webView
            // Not invisible: a WebView whose tree is invisible does not paint.
            host =
                Group(webView).apply {
                    isManaged = false
                    opacity = 0.0
                    isMouseTransparent = true
                    relocate(OFF_SCREEN, OFF_SCREEN)
                    (owner.scene.root as Pane).children += this
                }
            webView.engine.loadWorker
                .stateProperty()
                .addListener(loaded)
            webView.engine.loadPage(page)
        }

        private fun draw() {
            val webView = webView ?: return
            // Only the page's own load; emptying it on close is another.
            webView.engine.loadWorker
                .stateProperty()
                .removeListener(loaded)
            val step =
                try {
                    step(webView.engine)
                } catch (e: IOException) {
                    return fail(e.message.orEmpty())
                }
            if (step is Step.Done) {
                result.complete(step.value)
                return
            }
            val (width, height) = (step as Step.Draw).let { it.width to it.height }
            val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            val (viewWidth, viewHeight) = minOf(tile, image.width).toDouble() to minOf(tile, image.height).toDouble()
            webView.fixSize(viewWidth, viewHeight)
            timer = Snapshots(webView, image).also { it.start() }
        }

        private fun WebView.fixSize(
            width: Double,
            height: Double,
        ) {
            setMinSize(width, height)
            setPrefSize(width, height)
            setMaxSize(width, height)
            resize(width, height)
        }

        /** Snapshots the [webView] tile by tile into the [image]'s pixels on each pulse, as described at [Session]. */
        private inner class Snapshots(
            private val webView: WebView,
            private val image: BufferedImage,
        ) : AnimationTimer() {
            private val pixels = (image.raster.dataBuffer as DataBufferInt).data
            private val parameters = SnapshotParameters().apply { fill = Color.TRANSPARENT }
            private val viewWidth = minOf(tile, image.width)
            private val viewHeight = minOf(tile, image.height)
            private val tilePixels = IntArray(viewWidth * viewHeight)
            private val columns = (image.width + tile - 1) / tile
            private val tiles = columns * ((image.height + tile - 1) / tile)
            private var snapshot: WritableImage? = null
            private var index = 0
            private var pulses = 0
            private var previous: Int? = null

            init {
                shift()
            }

            override fun handle(now: Long) {
                if (result.isDone) return stop()
                if (++pulses < MIN_PULSES) return
                failOnError(::snap)
            }

            /** Lays the image out so that the tile at [index] is at the view's top left. */
            private fun shift() {
                val (x, y) = index % columns * tile to index / columns * tile
                webView.engine.executeScript(
                    "document.getElementById('svg').style.cssText = " +
                        "'width: ${image.width}px; height: ${image.height}px; left: -${x}px; top: -${y}px'",
                )
                pulses = 0
                previous = null
            }

            private fun snap() {
                // Once the window hides, nothing is painted any more.
                if (host?.scene?.window?.isShowing != true) {
                    stop()
                    return fail("The window closed")
                }
                val snapshot = webView.snapshot(parameters, snapshot).also { snapshot = it }
                if (snapshot.width.toInt() != viewWidth || snapshot.height.toInt() != viewHeight) {
                    stop()
                    return fail(
                        "Drawn at ${snapshot.width} × ${snapshot.height} px instead of $viewWidth × $viewHeight px",
                    )
                }
                val (x, y) = index % columns * tile to index / columns * tile
                val (width, height) = minOf(tile, image.width - x) to minOf(tile, image.height - y)
                val format = PixelFormat.getIntArgbInstance()
                snapshot.pixelReader.getPixels(0, 0, width, height, format, tilePixels, 0, width)
                val taken = tileSnapshot(tilePixels, width * height, previous, pulses)
                if (!taken.settled) {
                    previous = taken.hash
                    return
                }
                for (row in 0 until height) {
                    System.arraycopy(tilePixels, row * width, pixels, (y + row) * image.width + x, width)
                }
                if (++index < tiles) {
                    shift()
                } else {
                    stop()
                    result.complete(image)
                }
            }
        }

        /** Runs [step]; an error ends the call at once, with its message, instead of letting it time out. */
        fun failOnError(step: () -> Unit) {
            try {
                step()
            } catch (e: Throwable) {
                log.log(System.Logger.Level.ERROR, "Rasterising failed", e)
                timer?.stop()
                fail(e.message ?: e.javaClass.simpleName)
            }
        }

        private fun fail(message: String) {
            result.completeExceptionally(IOException(message))
        }

        /** Takes the view out of the window and frees the page's memory. */
        fun close() {
            timer?.stop()
            timer = null
            val webView = webView ?: return
            this.webView = null
            webView.engine.loadWorker
                .stateProperty()
                .removeListener(loaded)
            webView.engine.load("about:blank")
            host?.let { (it.parent as? Pane)?.children?.remove(it) }
            host = null
        }
    }

    companion object {
        /** The largest side of the view and of a snapshot, in pixels. */
        const val TILE = 1024

        /** Where the view is laid out in the window: far outside it, so that it is not drawn there even if shown. */
        private const val OFF_SCREEN = -20000.0

        /** The pulse of the first snapshot of a tile: the view shows the element's new size or position from the third. */
        private const val MIN_PULSES = 3
    }
}
