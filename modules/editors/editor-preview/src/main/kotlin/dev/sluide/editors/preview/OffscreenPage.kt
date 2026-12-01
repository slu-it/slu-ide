package dev.sluide.editors.preview

import javafx.application.Platform
import javafx.beans.value.ChangeListener
import javafx.concurrent.Worker
import javafx.scene.web.WebEngine
import netscape.javascript.JSException
import netscape.javascript.JSObject
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private val log = System.getLogger(OffscreenRun::class.java.name)

/**
 * What a page run in [runOffscreen] sent back: the [messages] the driver emitted, in order, and why the run ended
 * early ([failure], `null` if the driver finished). Messages that came in before a failure are kept.
 */
class OffscreenRun(
    val messages: List<String>,
    val failure: String?,
)

/**
 * Runs [driver] on a page with the [libraries] in an offscreen [WebEngine], created for each call and emptied
 * afterwards; blocking, never on the FX thread. The page has the preview's stylesheet, so that text is measured in the
 * preview's font. The driver is JavaScript that defines `async function sluideOffscreenRun()`: it reads its input with
 * `sluideOffscreen.input()` and reports each result with `sluideOffscreen.emit(text)`; a run ends when the function
 * returns or throws. What is not done within [timeout] is missing and the [OffscreenRun.failure] is "Timed out".
 * Unexpected failures are logged, [what] names the run there.
 */
fun runOffscreen(
    libraries: List<PageAsset>,
    driver: String,
    input: String,
    timeout: Duration,
    what: String,
): OffscreenRun {
    check(!Platform.isFxApplicationThread()) { "Rendering offscreen blocks; not on the FX thread" }
    val session = OffscreenSession(offscreenPage(libraries, driver), input)
    Platform.runLater(session::start)
    val failure =
        try {
            session.result.get(timeout.toMillis(), TimeUnit.MILLISECONDS)
            null
        } catch (_: TimeoutException) {
            "Timed out"
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause != null && cause !is IOException) {
                log.log(System.Logger.Level.ERROR, "Running $what offscreen failed unexpectedly", cause)
            }
            cause?.message ?: "Failed"
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            "Interrupted"
        } finally {
            // Here, so that a start that is still to come creates no engine, and later results are ignored.
            session.result.completeExceptionally(IllegalStateException("Ended"))
            Platform.runLater(session::close)
        }
    if (failure != null) log.log(System.Logger.Level.WARNING, "Running $what offscreen ended early: $failure")
    return OffscreenRun(session.bridge.messages.toList(), failure)
}

/** The page of [runOffscreen]: the preview's stylesheet, the [libraries], the [driver] and the call that runs it. */
internal fun offscreenPage(
    libraries: List<PageAsset>,
    driver: String,
): String =
    HtmlPage.render(
        dark = false,
        styles = listOf(HtmlPage.resource("/dev/sluide/editors/preview/preview.css")),
        scripts = libraries.map { it.text() } + driver + MAIN,
    ) {}

// Ends the run when the driver does: done, or the failure's message.
private const val MAIN =
    """
async function sluideOffscreenMain() {
    try {
        await sluideOffscreenRun();
        sluideOffscreen.done();
    } catch (error) {
        sluideOffscreen.fail(String((error && error.message) || error));
    }
}
"""

/**
 * One run's engine, on the FX thread: loads the [page], then runs it with the [input] that the page reads from the
 * [bridge]. The [result] completes when the driver is done.
 */
private class OffscreenSession(
    private val page: String,
    input: String,
) {
    val result = CompletableFuture<Unit>()

    // Held here: the page only keeps a weak reference to it.
    val bridge = OffscreenBridge(input, result)
    private var engine: WebEngine? = null
    private val loaded =
        ChangeListener<Worker.State> { _, _, state ->
            when (state) {
                Worker.State.SUCCEEDED -> run()
                Worker.State.FAILED, Worker.State.CANCELLED -> bridge.fail("Not loaded")
                else -> Unit
            }
        }

    fun start() {
        if (result.isDone) return
        val engine = WebEngine().also { engine = it }
        engine.loadWorker.stateProperty().addListener(loaded)
        engine.loadPage(page)
    }

    private fun run() {
        val engine = engine ?: return
        try {
            (engine.executeScript("window") as JSObject).setMember("sluideOffscreen", bridge)
            engine.executeScript("sluideOffscreenMain()")
        } catch (e: JSException) {
            bridge.fail(e.message ?: "Script failed")
        }
    }

    /** Frees the page's memory. */
    fun close() {
        val engine = engine ?: return
        this.engine = null
        engine.loadWorker.stateProperty().removeListener(loaded)
        engine.load("about:blank")
    }
}

/**
 * What the driver calls as `sluideOffscreen` (the script sees the public methods of this internal class):
 * what comes after the result is complete is ignored.
 */
internal class OffscreenBridge(
    private val input: String,
    private val result: CompletableFuture<Unit>,
) {
    val messages = CopyOnWriteArrayList<String>()

    fun input(): String = input

    fun emit(message: String) {
        if (!result.isDone) messages += message
    }

    fun done() {
        result.complete(Unit)
    }

    fun fail(message: String) {
        result.completeExceptionally(IllegalStateException(message))
    }
}
