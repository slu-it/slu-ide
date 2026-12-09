package dev.sluide.editors.bicep

import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.textediting.CommentSyntax
import javafx.concurrent.Worker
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
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Bicep files updated live (ADR 0209): the graph is swapped and drawn again. Needs a display (`uiTest`). */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class BicepLiveUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun PreviewFileView.script(code: String): Any? = fx { webView.engine.executeScript(code) }

    private fun PreviewFileView.awaitTrue(condition: String) =
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { script(condition) == true }

    private val svgText =
        "(function () { var s = document.querySelector('pre.mermaid svg'); return s ? s.textContent : ''; })()"

    private fun PreviewFileView.svgHas(label: String) = awaitTrue("$svgText.indexOf('$label') >= 0")

    private fun PreviewFileView.notice(shown: Boolean): String? {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (true) {
            val text =
                fx {
                    val banner = node.lookup(".preview-problem")
                    if (banner?.isVisible == true) (banner.lookup(".label") as Label).text else null
                }
            if ((text != null) == shown || System.nanoTime() > deadline) return text
            Thread.sleep(50) // polling for the notice; the deadline ends it
        }
    }

    private fun resource(name: String) =
        "resource $name 'Microsoft.Storage/storageAccounts@2023-01-01' = {\n  name: '$name'\n}\n"

    /** A view of [text] following the editor after a short pause; its page marked with `window.marker`. */
    private fun openLive(
        robot: FxRobot,
        text: String,
        preview: Preview = BicepPreview,
    ): PreviewFileView {
        val file = dir.resolve("main.bicep").apply { writeText(text) }
        val view =
            fx {
                PreviewFileView(
                    file,
                    checkNotNull(TestHighlighters.registry.forLanguage("bicep")),
                    preview,
                    CommentSyntax.SLASHES,
                    liveFloor = Duration.ofMillis(50),
                )
            }
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(PreviewMode.SPLIT) // Bicep opens in Source, where nothing is shown
            view.liveEnabled.set(true)
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED && view.pageIsCurrent() }
        }
        view.svgHas("first")
        view.script("window.marker = 1")
        return view
    }

    @Test
    fun `an edit swaps the graph in place and the new resource is drawn`(robot: FxRobot) {
        val view = openLive(robot, resource("first"))

        robot.interact { view.source.replaceText(resource("first") + resource("second")) }

        view.svgHas("second")
        assertEquals(1, view.script("window.marker"), "swapped, not loaded again")
    }

    @Test
    fun `a graph that cannot be read keeps the last graph with a notice, a readable one hides it`(robot: FxRobot) {
        // The real graph never throws on text: this preview fails on a marker.
        val failing =
            object : Preview by BicepPreview {
                override fun build(
                    text: String,
                    file: Path,
                    dark: Boolean,
                    root: Path,
                    state: Any?,
                ) = BicepPreview.built(text, dark) { if ("FAIL" in it) error("boom") else BicepResourceGraph.of(it) }
            }
        val view = openLive(robot, resource("first"), failing)

        robot.interact { view.source.replaceText(resource("first") + "FAIL\n") }

        assertEquals(
            "Showing the last valid text — The resource graph could not be read: boom",
            view.notice(shown = true),
        )
        assertTrue((view.script(svgText) as String).contains("first"), "the last graph stays")
        assertEquals(1, view.script("window.marker"))

        robot.interact { view.source.replaceText(resource("first") + resource("third")) }

        view.svgHas("third")
        assertNull(view.notice(shown = false))
    }

    @Test
    fun `load draws the graph of the text it is given`(robot: FxRobot) {
        val web = fx { WebView() }
        robot.interact { container.children.setAll(web) }

        robot.interact { BicepPreview.load(web.engine, dir.resolve("main.bicep"), resource("loaded"), false, dir) }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx {
                web.engine.executeScript(
                    "(document.querySelector('pre.mermaid svg') || { textContent: '' }).textContent.indexOf('loaded') >= 0",
                )
            } == true
        }
    }
}
