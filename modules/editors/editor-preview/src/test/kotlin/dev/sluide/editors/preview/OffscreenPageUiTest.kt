package dev.sluide.editors.preview

import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.time.Duration
import java.util.concurrent.ExecutionException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [runOffscreen] with a fake library and drivers on a real offscreen engine: a unit test cannot see WebKit load the
 * page, call the driver and answer through the bridge. Needs a display (`uiTest`).
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class OffscreenPageUiTest {
    @Start
    @Suppress("UNUSED_PARAMETER")
    fun start(stage: Stage) {
        // Nothing is shown: the page is drawn offscreen.
    }

    private val library = PageAsset("/dev/sluide/editors/preview/offscreen-library.js", PageAsset.Kind.SCRIPT)

    private fun run(
        driver: String,
        input: String = "",
        timeout: Duration = Duration.ofSeconds(30),
        libraries: List<PageAsset> = listOf(library),
    ) = runOffscreen(libraries, driver, input, timeout, "a test")

    @Test
    fun `the driver reads its input through the bridge and answers with the library's help, in order`() {
        val run =
            run(
                """
                async function sluideOffscreenRun() {
                    var words = JSON.parse(sluideOffscreen.input());
                    for (var i = 0; i < words.length; i++) sluideOffscreen.emit(sluideTestShout(words[i]));
                }
                """,
                input = "[\"a\", \"b\", \"c\"]",
            )

        assertEquals(listOf("A!", "B!", "C!"), run.messages)
        assertNull(run.failure)
    }

    @Test
    fun `a driver that throws fails the run with its message and keeps what it emitted`() {
        val run =
            run(
                """
                async function sluideOffscreenRun() {
                    sluideOffscreen.emit("first");
                    await Promise.resolve();
                    throw new Error("boom");
                }
                """,
            )

        assertEquals(listOf("first"), run.messages)
        assertEquals("boom", run.failure)
    }

    @Test
    fun `a driver that does not finish in time ends with Timed out`() {
        // The driver never ends, so the limit is only the time the test takes, not a race with the page.
        val run =
            run(
                "async function sluideOffscreenRun() { await new Promise(function () {}); }",
                timeout = Duration.ofSeconds(1),
            )

        assertEquals("Timed out", run.failure)
    }

    @Test
    fun `a page that cannot start its driver fails the run at once with the script's error`() {
        // A const of the name the page's own wrapper declares: that script is refused, so calling it is a TypeError.
        val started = System.nanoTime()
        val run = run("const sluideOffscreenMain = 0; async function sluideOffscreenRun() {}")

        assertTrue(run.failure.orEmpty().contains("TypeError"), run.failure)
        assertTrue(System.nanoTime() - started < Duration.ofSeconds(20).toNanos(), "failed, not timed out")
    }

    @Test
    fun `a thread that is interrupted while it waits ends the run with Interrupted and stays interrupted`() {
        Thread.currentThread().interrupt()
        val run = run("async function sluideOffscreenRun() { await new Promise(function () {}); }")

        // Read and cleared in one call, so that the interrupt does not reach the next test.
        val stillInterrupted = Thread.interrupted()
        assertEquals("Interrupted", run.failure)
        assertTrue(stillInterrupted)
    }

    @Test
    fun `without a library the page has none of its functions`() {
        val run =
            run(
                "async function sluideOffscreenRun() { sluideOffscreen.emit(typeof sluideTestShout); }",
                libraries = emptyList(),
            )

        assertEquals(listOf("undefined"), run.messages)
    }

    @Test
    fun `running on the FX thread is refused`() {
        val failure =
            assertFailsWith<ExecutionException> {
                WaitForAsyncUtils
                    .asyncFx<OffscreenRun> { run("async function sluideOffscreenRun() {}") }
                    .get()
            }
        assertIs<IllegalStateException>(failure.cause)
    }
}
