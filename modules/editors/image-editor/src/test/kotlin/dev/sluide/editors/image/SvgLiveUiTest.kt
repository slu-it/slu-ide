package dev.sluide.editors.image

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.sourceArea
import javafx.scene.Scene
import javafx.scene.control.Label
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.time.Duration
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The SVG preview follows the unsaved text (ADR 0209) in a real WebView. Needs a display, see `uiTest`. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class SvgLiveUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 600.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun svg(width: Int) = """<svg xmlns="http://www.w3.org/2000/svg" width="$width" height="10"></svg>"""

    /** The SVG text the page's image carries, null while there is none. */
    private fun PreviewFileView.shown(): String? =
        fx {
            (
                webView.engine.executeScript(
                    "document.querySelector('img') ? document.querySelector('img').src : null",
                ) as String?
            )?.substringAfter("base64,", "")
                ?.takeIf { it.isNotEmpty() }
                ?.let { String(Base64.getDecoder().decode(it)) }
        }

    private fun PreviewFileView.awaitShown(text: String) =
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            shown() ==
                text
        }

    private fun PreviewFileView.notice(): String? =
        fx {
            val banner = node.lookup(".preview-problem")
            if (banner?.isVisible == true) (banner.lookup(".label") as Label).text else null
        }

    private fun open(robot: FxRobot): PreviewFileView {
        val file = dir.resolve("a.svg").apply { writeText(svg(10)) }
        val view =
            fx { PreviewFileView(file, CoreHighlighters.xml, SvgPreview, liveFloor = Duration.ofMillis(50)) }
        robot.interact {
            container.children.setAll(view.node)
            view.liveEnabled.set(true)
        }
        view.awaitShown(svg(10))
        return view
    }

    @Test
    fun `a live update shows the unsaved SVG`(robot: FxRobot) {
        val view = open(robot)

        robot.interact { view.sourceArea.replaceText(0, view.sourceArea.length, svg(20)) }

        view.awaitShown(svg(20))
    }

    @Test
    fun `a half-typed SVG keeps the last page and shows the parser's message`(robot: FxRobot) {
        val view = open(robot)

        robot.interact { view.sourceArea.replaceText(0, view.sourceArea.length, "<svg><rect") }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.notice() != null }
        assertTrue(view.notice().orEmpty().startsWith("Showing the last valid text"), view.notice())
        assertTrue("Line 1, column" in view.notice().orEmpty(), view.notice())
        assertEquals(svg(10), view.shown())

        robot.interact { view.sourceArea.replaceText(0, view.sourceArea.length, svg(30)) }

        view.awaitShown(svg(30))
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.notice() == null }
    }

    @Test
    fun `load shows the SVG it is given`(robot: FxRobot) {
        val web = fx { WebView() }
        robot.interact { container.children.setAll(web) }

        robot.interact { SvgPreview.load(web.engine, dir.resolve("a.svg"), svg(40), false, dir) }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx {
                (
                    web.engine.executeScript(
                        "document.querySelector('img') ? document.querySelector('img').src : ''",
                    ) as String
                ).substringAfter("base64,", "")
                    .takeIf { it.isNotEmpty() }
                    ?.let { String(Base64.getDecoder().decode(it)) } == svg(40)
            }
        }
    }
}
