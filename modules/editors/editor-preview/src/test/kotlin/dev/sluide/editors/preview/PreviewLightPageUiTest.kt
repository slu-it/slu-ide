package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import javafx.application.ColorScheme
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A page whose body has the class `always-light` against the window's dark scheme (`preview.js`'s `sluide.setDark`).
 * Needs a display: the class is set by the page's script in WebKit.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewLightPageUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    @Test
    fun `a page that stays light does not turn dark with the window`(robot: FxRobot) {
        val preview = FakeLivePreview().apply { classesOf = { listOf("always-light") } }
        val file = dir.resolve("a.prv").apply { writeText("a") }
        val view = fx { PreviewFileView(file, CoreHighlighters.json, preview) }
        robot.interact { container.children.setAll(view.node) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }
        }

        robot.interact { container.scene.preferences.colorScheme = ColorScheme.DARK }

        assertEquals(false, fx { view.webView.engine.executeScript("document.body.classList.contains('dark')") })
    }
}
