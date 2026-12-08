package dev.sluide.editors.jsonyaml.json

import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.keyPress
import dev.sluide.editors.preview.press
import javafx.concurrent.Worker
import javafx.event.Event
import javafx.event.EventHandler
import javafx.event.EventType
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.input.KeyCode
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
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
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The zoom of the JSON preview: its toolbar and the alignment with the source after a zoom. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class JsonZoomUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()
    private lateinit var stage: Stage

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        stage.scene = Scene(container, 1000.0, 600.0)
        stage.show()
    }

    /** The stage is shared with the other test classes: sizing it to the scene again lets it follow their scenes. */
    @AfterEach
    fun sizeStageToScene() {
        fx { stage.sizeToScene() }
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun awaitShows(
        view: PreviewFileView,
        text: String,
    ) {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx {
                val engine = view.webView.engine
                engine.loadWorker.state == Worker.State.SUCCEEDED &&
                    engine.document
                        ?.documentElement
                        ?.textContent
                        .orEmpty()
                        .contains(text)
            }
        }
        WaitForAsyncUtils.waitForFxEvents()
    }

    /** Fires [event] at [target] and returns whether a filter consumed it (it did not reach the container). */
    @Suppress("UNCHECKED_CAST")
    private fun <T : Event> fire(
        target: Node,
        event: T,
    ): Boolean {
        var reached = false
        val handler = EventHandler<T> { reached = true }
        val type = event.eventType as EventType<T>
        fx {
            container.addEventHandler(type, handler)
            try {
                Event.fireEvent(target, event)
            } finally {
                container.removeEventHandler(type, handler)
            }
        }
        return !reached
    }

    private fun PreviewFileView.key(
        code: KeyCode,
        shortcut: Boolean = true,
    ) = fire(webView, keyPress(code, shortcut = shortcut))

    private fun PreviewFileView.scale() = fx { zoom.scale }

    private fun PreviewFileView.label() = fx { zoom.level.text }

    private fun PreviewFileView.webZoom() = fx { webView.zoom }

    private fun PreviewFileView.press(
        robot: FxRobot,
        button: Button,
    ) = robot.interact { button.fire() }

    /** Asserts that scale, label and `WebView.zoom` all say [scale]. */
    private fun assertZoom(
        view: PreviewFileView,
        scale: Double,
        label: String,
    ) {
        assertEquals(label, view.label())
        assertEquals(scale, view.scale(), 1e-9)
        assertEquals(scale, view.webZoom(), 1e-9)
    }

    private fun PreviewFileView.toolbar() = fx { node.lookup(".preview-toolbar") as WrappingToolbar }

    @Test
    fun `the left of the toolbar keeps the buttons of the preview`(robot: FxRobot) {
        // Soft Wrap of the source comes first (ADR 0130), then the preview's own buttons.
        val file = dir.resolve("data.json").apply { writeText("""{"a": 1}""") }
        val json = fx { JsonFileViewer().open(file) as PreviewFileView }
        robot.interact { container.children.setAll(json.node) }
        fx {
            // All in the first group's form, in this order.
            val form = json.source.softWrapButton.parent.childrenUnmodifiable
            assertTrue(form.indexOf(json.source.softWrapButton) == 0, "Soft Wrap first")
            assertTrue(form.indexOf(json.folds!!.node) == 1, "then Collapse and Expand")
            assertTrue(form.indexOf(json.copyFormatted!!.node) == 2, "then Copy Formatted")
            assertTrue(
                json.toolbar().leading.first().let { first ->
                    generateSequence(form[0].parent) { it.parent }.any {
                        it ===
                            first
                    }
                },
            )
        }
    }

    @Test
    fun `a JSON preview lines up with the top line of the source again after a zoom`(robot: FxRobot) {
        val text = (1..400).joinToString(",\n", prefix = "{\n", postfix = "\n}\n") { "  \"key$it\": $it" }
        assertAlignsAfterZoom(robot, "long.json", text, "key400") { JsonFileViewer().open(it) }
    }

    private fun assertAlignsAfterZoom(
        robot: FxRobot,
        name: String,
        text: String,
        last: String,
        open: (Path) -> FileView,
    ) {
        val file = dir.resolve(name).apply { writeText(text) }
        val view = fx { open(file) as PreviewFileView }
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(PreviewMode.SPLIT)
        }
        awaitShows(view, last)

        fun previewTop() = fx { view.webView.engine.executeScript("sluide.topLine()") as Number }.toInt()

        fun sourceTop() = fx { view.source.topLine }

        fun awaitAligned() = WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { abs(previewTop() - sourceTop()) <= 2 }

        robot.interact { view.source.showLineAtTop(300) }
        awaitAligned()
        assertTrue(sourceTop() in 290..310, "source at ${sourceTop()}")

        repeat(3) { view.key(KeyCode.EQUALS) }
        assertEquals(2.0, view.scale(), 1e-9)
        awaitAligned()

        view.key(KeyCode.DIGIT0)
        awaitAligned()
        repeat(2) { view.key(KeyCode.MINUS) }
        awaitAligned()
    }
}
