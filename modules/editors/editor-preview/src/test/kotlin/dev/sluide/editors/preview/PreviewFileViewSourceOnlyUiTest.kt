package dev.sluide.editors.preview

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
import kotlin.test.assertNull

/**
 * [PreviewFileViewer.openSourceOnly]: the view starts in Source and renders nothing until the user shows the preview
 * (ADR 0220). The remote requests a page would make are tested with the Markdown and HTML previews. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewFileViewSourceOnlyUiTest {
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
    fun `a preview shown alone by default opens source-only in Source and renders once the user shows it`(
        robot: FxRobot,
    ) {
        val file = dir.resolve("a.ipynb").apply { writeText("{}") }
        val view = fx { PreviewOnlyViewer().openSourceOnly(file) as PreviewFileView }
        robot.interact { container.children.setAll(view.node) }

        // This preview renders on the FX thread when the view is created: a render would have set the page's text.
        assertEquals(PreviewMode.SOURCE, fx { view.mode.get() })
        assertNull(fx { view.shownText })
        assertEquals(Worker.State.READY, fx { view.webView.engine.loadWorker.state })

        robot.interact { view.mode.set(PreviewMode.SPLIT) }

        assertEquals("{}", fx { view.shownText })
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }
        }
        robot.interact { view.dispose() }
    }
}
