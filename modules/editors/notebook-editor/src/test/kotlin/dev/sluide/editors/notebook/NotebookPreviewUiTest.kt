package dev.sluide.editors.notebook

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.TestHighlighters
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.control.Label
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.time.Duration
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The notebook preview in a real WebView. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class NotebookPreviewUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun PreviewFileView.script(code: String): Any? =
        WaitForAsyncUtils.asyncFx<Any?> { webView.engine.executeScript(code) }.get()

    @Test
    fun `a notebook opens rendered, with its outputs`(robot: FxRobot) {
        val png =
            ByteArrayOutputStream().also {
                ImageIO.write(
                    BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB),
                    "png",
                    it,
                )
            }
        val image = Base64.getEncoder().encodeToString(png.toByteArray())
        val json =
            """{"metadata": {}, "cells": [{"cell_type": "code", "execution_count": 1, "source": "plot()", """ +
                """"outputs": [{"output_type": "display_data", "data": {"image/png": "$image"}}]}]}"""
        val file = dir.resolve("analysis.ipynb").apply { writeText(json) }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    NotebookFileViewer(TestHighlighters.registry, null).open(file) as PreviewFileView
                }.get()
        robot.interact { container.children.setAll(view.node) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }.get()
        }
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(PreviewMode.PREVIEW, view.mode.get())
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) {
            view.script("document.querySelector('.output img').complete") == true
        }
        assertEquals(40, (view.script("document.querySelector('.output img').naturalWidth") as Number).toInt())
        assertEquals("In [1]:", view.script("document.querySelector('.prompt').textContent"))
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun notebook(code: String) = """{"cells": [{"cell_type": "code", "source": "$code", "outputs": []}]}"""

    private fun PreviewFileView.code() = script("document.querySelector('.cell.code pre').textContent")

    private fun PreviewFileView.notice(): String? =
        fx {
            val banner = node.lookup(".preview-problem")
            if (banner?.isVisible == true) (banner.lookup(".label") as Label).text else null
        }

    @Test
    fun `a live update shows the unsaved notebook, an invalid one keeps the last page with the parser's message`(
        robot: FxRobot,
    ) {
        val file = dir.resolve("analysis.ipynb").apply { writeText(notebook("one()")) }
        val view =
            fx {
                PreviewFileView(
                    file,
                    CoreHighlighters.json,
                    NotebookPreview(null, TestHighlighters.registry::forLanguage),
                    liveFloor = Duration.ofMillis(50),
                )
            }
        robot.interact {
            container.children.setAll(view.node)
            view.liveEnabled.set(true)
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.pageIsCurrent() } }
        assertEquals("one()", view.code())

        robot.interact { view.source.replaceText(notebook("two()")) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.pageIsCurrent() } && view.code() == "two()" }

        robot.interact { view.source.replaceText("""{"cells": [""") }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.notice() != null }
        assertTrue(view.notice().orEmpty().startsWith("Showing the last valid text — Not a valid notebook: "))
        assertEquals("two()", view.code())
    }
}
