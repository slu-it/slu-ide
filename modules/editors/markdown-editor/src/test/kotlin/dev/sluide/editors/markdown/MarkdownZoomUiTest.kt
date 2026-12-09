package dev.sluide.editors.markdown

import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.keyPress
import dev.sluide.editors.preview.scrollEvent
import dev.sluide.editors.preview.sourceArea
import javafx.application.ColorScheme
import javafx.concurrent.Worker
import javafx.event.Event
import javafx.event.EventHandler
import javafx.event.EventType
import javafx.scene.Node
import javafx.scene.Scene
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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Zoom of the Markdown preview with `WebView.zoom` (ADR 0083): the wiring of its keys, buttons and wheel, its toolbar
 * and the alignment with the source after a zoom. The shared zoom behavior is tested in `DocumentZoomUiTest` over JSON
 * and HTML. Needs a display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MarkdownZoomUiTest {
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

    private fun open(
        robot: FxRobot,
        name: String,
        text: String,
    ): PreviewFileView {
        val file = dir.resolve(name).apply { writeText(text) }
        val view =
            fx { MarkdownFileViewer(TestHighlighters.registry, TestFences.registry).open(file) as PreviewFileView }
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(PreviewMode.SPLIT)
        }
        return view
    }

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

    private fun PreviewFileView.key(code: KeyCode) = fire(webView, keyPress(code, shortcut = true))

    private fun PreviewFileView.scale() = fx { zoom.scale }

    @Test
    fun `a key, a button and the wheel zoom the preview, whose page sees the scale`(robot: FxRobot) {
        val view = open(robot, "README.md", "# Title\n\nText\n")
        awaitShows(view, "Title")

        assertTrue(view.key(KeyCode.EQUALS), "consumed")
        assertEquals(1.25, view.scale(), 1e-9)
        assertEquals(1.25, fx { view.webView.zoom }, 1e-9)
        robot.interact { view.zoom.actualSizeButton.fire() }
        assertEquals(1.0, view.scale(), 1e-9)
        assertTrue(fire(view.webView, scrollEvent(40.0, shortcut = true)), "consumed")
        assertEquals(1.1, view.scale(), 1e-9)
        assertEquals(1.1, fx { view.webView.zoom }, 1e-9)
    }

    @Test
    fun `the controls show in Split and Preview, not in Source, as three buttons before the mode toggles`(
        robot: FxRobot,
    ) {
        val view = open(robot, "README.md", "# Title\n\nText\n")
        awaitShows(view, "Title")
        for (mode in listOf(PreviewMode.SPLIT, PreviewMode.PREVIEW)) {
            robot.interact { view.mode.set(mode) }
            assertTrue(fx { view.zoom.node.isVisible }, "visible in $mode")
            assertTrue(fx { view.zoom.node.isManaged }, "managed in $mode")
        }
        robot.interact { view.mode.set(PreviewMode.SOURCE) }
        assertFalse(fx { view.zoom.node.isVisible }, "hidden in Source")
        assertFalse(fx { view.zoom.node.isManaged }, "unmanaged in Source")
        robot.interact { view.mode.set(PreviewMode.SPLIT) }

        assertNull(view.zoom.fitButton, "documents have no Fit")
        assertEquals(3, fx { view.node.lookupAll(".zoom-button").size }, "zoom out, zoom in and 100%")
        val toolbar = fx { view.node.lookup(".preview-toolbar") as WrappingToolbar }
        val groups = fx { toolbar.trailing.toList() }
        assertEquals(
            groups.size - 2,
            fx { groups.indexOf(groupOf(view.zoom.node)) },
            "directly before the mode toggles' group",
        )
        assertEquals(
            List(PreviewMode.entries.size) { groups.last() },
            fx { view.node.lookupAll(".preview-mode").map { groupOf(it) } },
        )
    }

    @Test
    fun `the zoom survives saving the file and rendering the page again`(robot: FxRobot) {
        val view = open(robot, "README.md", "# INITIALMARK\n\nText\n")
        awaitShows(view, "INITIALMARK")
        view.key(KeyCode.EQUALS)
        assertEquals(1.25, view.scale(), 1e-9)

        robot.interact { view.sourceArea.replaceText(0, view.sourceArea.length, "# REPLACEDMARK\n\nText\n") }
        robot.interact { view.save() }
        awaitShows(view, "REPLACEDMARK")

        assertEquals(1.25, view.scale(), 1e-9)
        assertEquals(1.25, fx { view.webView.zoom }, 1e-9)
        assertEquals("125%", fx { view.zoom.level.text })
    }

    @Test
    fun `the zoom survives a change of the theme`(robot: FxRobot) {
        val view = open(robot, "README.md", "# Title\n\nText\n")
        awaitShows(view, "Title")
        view.key(KeyCode.EQUALS)
        try {
            robot.interact { container.scene.preferences.colorScheme = ColorScheme.DARK }
            awaitShows(view, "Title")
            assertEquals(1.25, view.scale(), 1e-9)
            assertEquals(1.25, fx { view.webView.zoom }, 1e-9)
        } finally {
            robot.interact { container.scene.preferences.colorScheme = ColorScheme.LIGHT }
        }
    }

    private fun groupOf(node: Node) =
        generateSequence(node) { it.parent }.filterIsInstance<ToolbarGroup>().firstOrNull()

    @Test
    fun `the left of the toolbar has Soft Wrap and the table of contents`(robot: FxRobot) {
        val view = open(robot, "README.md", "# Title\n")
        val leading = fx { (view.node.lookup(".preview-toolbar") as WrappingToolbar).leading.toList() }

        assertEquals(1, leading.size, "the first group, without contributed ones")
        assertSame(leading[0], fx { groupOf(view.source.softWrapButton) })
        val form =
            fx {
                view.toc!!
                    .button.parent.childrenUnmodifiable
                    .toList()
            }
        assertSame(view.source.softWrapButton, form[0], "Soft Wrap first")
        assertSame(view.toc!!.button, form[1], "the table of contents after Soft Wrap")
        assertTrue("preview-live-toggle" in form[2].styleClass, "then Live Preview (ADR 0209)")
        assertSame(checkNotNull(view.export).button, form[3], "Export after them")
    }

    @Test
    fun `the preview lines up with the top line of the source again after a zoom`(robot: FxRobot) {
        val text = (1..400).joinToString("\n\n", postfix = "\n") { "Paragraph $it with a few words in it." }
        val view = open(robot, "long.md", text)
        awaitShows(view, "Paragraph 400")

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
