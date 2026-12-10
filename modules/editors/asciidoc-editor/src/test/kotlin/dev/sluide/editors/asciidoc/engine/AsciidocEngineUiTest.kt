package dev.sluide.editors.asciidoc.engine

import javafx.application.Platform
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The app's engine (`AsciidocEngine()`) against the real FX thread: its callbacks go there through
 * `Platform.runLater`, and it refuses to convert there. A UI test because only a started FX toolkit has that thread.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class AsciidocEngineUiTest {
    @TempDir
    lateinit var root: Path

    // A JRuby of its own, shut down after the test: the unit tests share another one.
    private val engine = AsciidocEngine()

    @AfterEach
    fun close() = engine.close()

    @Test
    fun `whenReady runs its callback on the FX thread and convert refuses that thread`(robot: FxRobot) {
        val onFxThread = CompletableFuture<Boolean>()

        engine.whenReady { onFxThread.complete(Platform.isFxApplicationThread()) }
        // The slow part, JRuby's start, is waited for apart: a callback that never comes then fails within seconds.
        assertTrue(engine.awaitReady(within(60)))

        assertTrue(onFxThread.get(10, TimeUnit.SECONDS))
        var refusal: Throwable? = null
        robot.interact {
            refusal =
                runCatching { engine.convert("text", root.resolve("a.adoc"), root) }.exceptionOrNull()
        }
        assertEquals("AsciiDoc is converted off the FX thread", refusal?.message)
    }
}
