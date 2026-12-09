package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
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
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Where the preview of a view is scrolled (`PreviewScroll`): side by side with the source's top line, alone where it
 * was. Needs a display, see the `uiTest` Gradle task: the source's lines and the page's blocks are laid out.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewScrollUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    /** 200 lines; the page has a block of 40 px for each line after the first, marked with its line. */
    private val text = (0 until 200).joinToString("\n") { "l$it" }

    private val preview =
        FakeLivePreview(syncsScroll = true).apply {
            appendix = (1 until 200).joinToString("") { "<div data-line=\"$it\" style=\"height: 40px\">$it</div>" }
        }

    private fun open(robot: FxRobot): Pair<Path, PreviewFileView> {
        val file = dir.resolve("a.prv").apply { writeText(text) }
        val view = fx { PreviewFileView(file, CoreHighlighters.json, preview) }
        robot.interact { container.children.setAll(view.node) }
        awaitLoaded(view)
        return file to view
    }

    private fun awaitLoaded(view: PreviewFileView) {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx {
                view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED &&
                    view.script("document.getElementById('text')") != null
            }
        }
        WaitForAsyncUtils.waitForFxEvents()
    }

    private fun PreviewFileView.script(script: String): Any? = fx { webView.engine.executeScript(script) }

    private fun PreviewFileView.scrollY() = (script("window.scrollY") as Number).toDouble()

    /** How far the block of source [line] is from the top of the preview, in pixels. */
    private fun PreviewFileView.offsetOf(line: Int) =
        (script("document.querySelector('[data-line=\"$line\"]').getBoundingClientRect().top") as Number).toDouble()

    @Test
    fun `side by side, the preview scrolls with the source`(robot: FxRobot) {
        val (_, view) = open(robot)

        robot.interact { view.sourceArea.showParagraphAtTop(100) }

        assertTrue(view.scrollY() > 100.0)
        assertEquals(0.0, view.offsetOf(100), 5.0)
    }

    @Test
    fun `showing the source again lines the preview up with it`(robot: FxRobot) {
        val (_, view) = open(robot)
        robot.interact { view.sourceArea.showParagraphAtTop(100) }
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        view.script("window.scrollTo(0, 0)")

        robot.interact { view.mode.set(PreviewMode.SPLIT) }

        assertEquals(0.0, view.offsetOf(100), 5.0)
    }

    @Test
    fun `after a reload the preview keeps its place`(robot: FxRobot) {
        val (file, view) = open(robot)
        robot.interact { view.sourceArea.showParagraphAtTop(60) }

        file.writeText("$text\nadded")
        robot.interact { view.reload() }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            view.script("document.getElementById('text').title") ==
                "$text\nadded"
        }
        awaitLoaded(view)
        assertEquals(0.0, view.offsetOf(60), 5.0)

        // Shown alone, the preview goes back to its own scroll position.
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        view.script("window.scrollTo(0, 700)")
        file.writeText("$text\nchanged")
        robot.interact { view.reload() }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            view.script("document.getElementById('text').title") ==
                "$text\nchanged"
        }
        awaitLoaded(view)
        assertEquals(700.0, view.scrollY(), 1.0)
    }

    @Test
    fun `a page shown alone keeps its place while the next text comes during a load`(robot: FxRobot) {
        val live = FakeLivePreview().apply { appendix = "<div style=\"height: 3000px\"></div>" }
        val file = dir.resolve("b.prv").apply { writeText("zero") }
        val view = fx { PreviewFileView(file, CoreHighlighters.json, live, liveFloor = Duration.ofMillis(50)) }
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(PreviewMode.PREVIEW)
            view.liveEnabled.set(true)
        }
        awaitLoaded(view)
        view.script("window.scrollTo(0, 700)")
        HeldImageServer().use { held ->
            live.appendix = "${held.image}<div style=\"height: 3000px\"></div>"
            robot.interact { view.source.replaceText("one") }
            assertTrue(held.requested.await(10, TimeUnit.SECONDS), "the page of one loads its image")

            // Typing on while that page still loads: its scroll position is no place to go back to.
            live.appendix = "<div style=\"height: 3000px\"></div>"
            robot.interact { view.source.replaceText("two") }
            WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
                view.script("document.getElementById('text').title") ==
                    "two"
            }
            held.release()
        }
        awaitLoaded(view)

        assertEquals(700.0, view.scrollY(), 1.0)
    }

    @Test
    fun `side by side, a zoomed preview lines up with the source again`(robot: FxRobot) {
        val (_, view) = open(robot)
        robot.interact { view.sourceArea.showParagraphAtTop(100) }

        robot.interact { view.zoom.zoomIn() }

        assertEquals(0.0, view.offsetOf(100), 5.0)
    }
}
