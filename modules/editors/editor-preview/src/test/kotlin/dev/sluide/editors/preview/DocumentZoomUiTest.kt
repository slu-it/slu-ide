package dev.sluide.editors.preview

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import javafx.application.ColorScheme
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Zoom of the previews that zoom as documents with `WebView.zoom` (ADR 0083), over a fixture viewer: controls per mode, keys,
 * button, wheel and what keeps the zoom. The types' own toolbars and alignment are tested in their modules. Needs a
 * display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class DocumentZoomUiTest {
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

    private fun show(
        robot: FxRobot,
        mode: PreviewMode = PreviewMode.SPLIT,
    ): PreviewFileView {
        val file = dir.resolve("a.txtpage").apply { writeText(INITIAL) }
        val view = fx { TextPageViewer().open(file) as PreviewFileView }
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(mode)
        }
        awaitShows(view, INITIAL)
        return view
    }

    private fun shows(
        view: PreviewFileView,
        text: String,
    ) = fx {
        val engine = view.webView.engine
        engine.loadWorker.state == Worker.State.SUCCEEDED &&
            engine.document
                ?.documentElement
                ?.textContent
                .orEmpty()
                .contains(text)
    }

    private fun awaitShows(
        view: PreviewFileView,
        text: String,
    ) {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { shows(view, text) }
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
    fun `the compact node zooms the web view`() {
        val webView = fx { javafx.scene.web.WebView() }
        val zoom = fx { DocumentZoom(webView).also { it.install() } }
        val menu = fx { zoom.compactNode as javafx.scene.control.MenuButton }
        fx { menu.items.first { it.text == "Zoom In" }.fire() }
        assertEquals(1.25, fx { webView.zoom }, 1e-9)
    }

    @Test
    fun `the controls show in Split and Preview, not in Source, as three buttons before the mode toggles`(
        robot: FxRobot,
    ) {
        run {
            val view = show(robot)
            for (mode in listOf(PreviewMode.SPLIT, PreviewMode.PREVIEW)) {
                robot.interact { view.mode.set(mode) }
                assertTrue(fx { view.zoom.node.isVisible }, "visible in $mode")
                assertTrue(fx { view.zoom.node.isManaged }, "managed in $mode")
            }
            robot.interact { view.mode.set(PreviewMode.SOURCE) }
            assertFalse(fx { view.zoom.node.isVisible }, "hidden in Source")
            assertFalse(fx { view.zoom.node.isManaged }, "unmanaged in Source")
            robot.interact { view.mode.set(PreviewMode.SPLIT) }
            assertTrue(fx { view.zoom.node.isVisible })

            // Documents have no Fit and open at 100 percent.
            assertNull(view.zoom.fitButton)
            assertFalse(fx { view.zoom.fit })
            assertEquals(3, fx { view.node.lookupAll(".zoom-button").size }, "zoom out, zoom in and 100%")
            assertEquals(
                emptyList(),
                fx {
                    view
                        .toolbar()
                        .let { it.leading + it.trailing }
                        .filterIsInstance<ToggleButton>()
                        .filter { it.text == "Fit" }
                },
            )
            assertZoom(view, 1.0, "100%")

            // A group of its own after the actions' group, directly before the mode toggles' group.
            val groups = fx { view.toolbar().trailing.toList() }
            val zoomGroup = fx { groups.indexOf(groupOf(view.zoom.node)) }
            assertEquals(groups.size - 2, zoomGroup, "directly before the mode toggles")
            assertEquals(
                List(PreviewMode.entries.size) { groups.last() },
                fx { view.node.lookupAll(".preview-mode").map { groupOf(it) } },
            )
            for (action in view.actionButtons) assertTrue(fx { groups.indexOf(groupOf(action)) } in 0 until zoomGroup)
        }
    }

    private fun groupOf(node: Node) =
        generateSequence(node) { it.parent }.filterIsInstance<ToolbarGroup>().firstOrNull()

    @Test
    fun `a key, a button and the wheel zoom each preview, whose page sees the scale`(robot: FxRobot) {
        // The input handling itself is tested in ZoomControlsUiTest; this checks the wiring of each preview.
        run {
            val view = show(robot)
            assertTrue(view.key(KeyCode.EQUALS), "consumed")
            assertZoom(view, 1.25, "125%")
            view.press(robot, view.zoom.actualSizeButton)
            assertZoom(view, 1.0, "100%")
            assertTrue(fire(view.webView, scrollEvent(40.0, shortcut = true)), "consumed")
            assertZoom(view, 1.1, "110%")
        }
    }

    @Test
    fun `the zoom survives saving the file and rendering the page again`(robot: FxRobot) {
        run {
            val view = show(robot)
            view.key(KeyCode.EQUALS)
            view.key(KeyCode.EQUALS)
            assertZoom(view, 1.5, "150%")

            robot.interact { view.sourceArea.replaceText(0, view.sourceArea.length, REPLACED) }
            robot.interact { view.save() }
            awaitShows(view, REPLACED)

            assertZoom(view, 1.5, "150%")
        }
    }

    @Test
    fun `the zoom survives a change of the theme`(robot: FxRobot) {
        run {
            val view = show(robot)
            view.key(KeyCode.EQUALS)
            try {
                robot.interact { container.scene.preferences.colorScheme = ColorScheme.DARK }
                awaitShows(view, INITIAL)
                assertZoom(view, 1.25, "125%")
            } finally {
                robot.interact { container.scene.preferences.colorScheme = ColorScheme.LIGHT }
            }
        }
    }

    private companion object {
        const val INITIAL = "INITIALMARK"
        const val REPLACED = "REPLACEDMARK"
    }
}
