package dev.sluide.editors.html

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
import javafx.scene.control.ToggleButton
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The zoom of the HTML preview: its Scripts toggle and what keeps the zoom when scripts go on and off. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class HtmlZoomUiTest {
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

    private fun show(robot: FxRobot): PreviewFileView {
        val file = dir.resolve("index.html").apply { writeText("<html><body><h1>$INITIAL</h1></body></html>") }
        val view = fx { HtmlFileViewer().open(file) as PreviewFileView }
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(PreviewMode.SPLIT)
        }
        awaitShows(view, INITIAL)
        return view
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
    fun `the left of the toolbar has Scripts after Soft Wrap`(robot: FxRobot) {
        val html = show(robot)
        val scripts = fx { html.node.lookup(".preview-scripts") as ToggleButton }
        assertEquals("Scripts", scripts.text)
        fx {
            // Beside Soft Wrap in the first group of the toolbar, after it.
            val form = scripts.parent.childrenUnmodifiable
            assertTrue(
                html.toolbar().leading.first().let { first ->
                    generateSequence(scripts as Node) { it.parent }.any {
                        it ===
                            first
                    }
                },
            )
            assertTrue(
                form.indexOf(html.source.softWrapButton) in 0 until form.indexOf(scripts),
                "Scripts after Soft Wrap",
            )
        }
        assertEquals(
            "Run the page's scripts. They can read the files served with the page.",
            fx { scripts.tooltip.text },
        )
        assertFalse(html.scripts.get(), "scripts are off by default")
    }

    @Test
    fun `the zoom of an HTML page survives turning its scripts on and off`(robot: FxRobot) {
        val view = show(robot)
        view.confirmScripts = { true }
        view.key(KeyCode.EQUALS)
        assertZoom(view, 1.25, "125%")

        robot.interact { view.scripts.set(true) }
        awaitShows(view, INITIAL)
        assertZoom(view, 1.25, "125%")
        view.key(KeyCode.EQUALS)
        assertZoom(view, 1.5, "150%")

        robot.interact { view.scripts.set(false) }
        awaitShows(view, INITIAL)
        assertZoom(view, 1.5, "150%")
    }

    private companion object {
        const val INITIAL = "INITIALMARK"
    }
}
