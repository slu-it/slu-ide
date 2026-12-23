package dev.sluide.editors.preview

import dev.sluide.editors.preview.FigureSamples.drawing
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.input.DataFormat
import javafx.scene.input.DragEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.TestDragboards
import javafx.scene.input.TransferMode
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.io.File
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What a drawing in the maximized view of a figure (ADR 0219) can do and what leads away from it: links, drops, scripts
 * and a page that goes elsewhere. Needs a display: WebKit follows links and drops itself unless it is kept from it.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class FigureViewLinksUiTest {
    private val container = StackPane()
    private lateinit var opened: OpenFigureView
    private val view get() = opened.view
    private val page get() = opened.page
    private val calls get() = opened.calls

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 600.0, 420.0)
        // The stage is another test's too, which may have changed its size.
        stage.sizeToScene()
        stage.show()
    }

    private fun open(content: FigureContent) {
        opened = OpenFigureView(container, content)
    }

    private fun <T> fx(block: () -> T): T = page.fx(block)

    /** Clicks [button] in the middle of the shown figure. */
    private fun click(button: MouseButton = MouseButton.PRIMARY) =
        page.box(OpenFigureView.FIGURE).let { page.clickAt(it.x, it.y, button) }

    /** Asserts that the owner was told [expected] and nothing else, and that the figure still shows, fitted. */
    private fun assertTold(vararg expected: String) {
        if (expected.isNotEmpty()) runCatching { page.until { calls.isNotEmpty() } }
        assertEquals(expected.toList(), calls)
        // A navigation begins some time after the input.
        page.settle()
        assertEquals(expected.toList(), calls)
        assertEquals("", fx { view.webView.engine.location }.orEmpty().removePrefix("about:blank"))
        assertEquals(true, page.script("!!${OpenFigureView.FIGURE}"))
        assertTrue(fx { view.zoom.fit })
    }

    @Test
    fun `nothing in a drawing runs as a script`() {
        val bad = "window.bad = (window.bad || '') + "
        open(
            FigureContent(
                "<div><svg width=\"300\" height=\"200\" onload=\"$bad 'load'\" onclick=\"$bad 'click'\">" +
                    "<script>$bad 'script'</script>" +
                    "<rect width=\"300\" height=\"200\" onmousemove=\"$bad 'move'\"></rect>" +
                    "<foreignObject width=\"9\" height=\"9\"><img src=\"x:y\" onerror=\"$bad 'error'\"></foreignObject></svg></div>",
                FigureKind.DRAWING,
                false,
            ),
        )
        click()
        page.settle()
        assertEquals("undefined", page.script("typeof window.bad"))
        assertFalse(fx { view.zoom.fit }, "the click was the page's")
    }

    @ParameterizedTest
    @CsvSource("href, PRIMARY", "xlink:href, PRIMARY", "href, MIDDLE", "xlink:href, MIDDLE")
    fun `a link in a drawing goes to the owner, and the figure stays as it is`(
        attribute: String,
        button: MouseButton,
    ) {
        open(
            drawing(
                "width=\"300\" height=\"200\"",
                "<a $attribute=\"https://example.invalid/a\"><rect width=\"300\" height=\"200\"></rect></a>",
            ),
        )
        click(button)
        assertTold("open https://example.invalid/a")
    }

    @Test
    fun `a middle click beside a link does nothing`() {
        open(drawing("width=\"300\" height=\"200\""))
        click(MouseButton.MIDDLE)
        assertTold()
    }

    /** Drags [content] of another application over the page and drops it; returns the drop. */
    private fun drop(content: Map<DataFormat, Any>): DragEvent =
        fx {
            val dragboard = TestDragboards.of(content)
            val screen = view.webView.localToScreen(300.0, 200.0)
            val scene = view.webView.localToScene(300.0, 200.0)
            // The order of JavaFX's scene.
            listOf(DragEvent.DRAG_ENTERED, DragEvent.DRAG_OVER, DragEvent.DRAG_DROPPED, DragEvent.DRAG_EXITED)
                .map {
                    DragEvent(it, dragboard, scene.x, scene.y, screen.x, screen.y, TransferMode.COPY, null, null, null)
                }.onEach { Event.fireEvent(view.webView, it) }[2]
        }

    @ParameterizedTest
    @ValueSource(strings = ["https://example.invalid/a", "file:///folder/a.md"])
    fun `a dropped link or file goes to the owner, and the figure stays as it is`(address: String) {
        open(drawing("width=\"300\" height=\"200\""))
        val content = mutableMapOf<DataFormat, Any>(DataFormat.URL to address)
        if (address.startsWith("file:")) content[DataFormat.FILES] = listOf(File(URI(address)))
        val dropped = drop(content)
        assertTold("open $address")
        assertTrue(dropped.isDropCompleted)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `dropped text does nothing, also after a link was dropped`(afterLink: Boolean) {
        open(drawing("width=\"300\" height=\"200\""))
        // The web view keeps the content of the first drag, and takes the next one for it.
        if (afterLink) drop(mapOf(DataFormat.URL to "https://example.invalid/b"))
        calls.clear()
        val dropped = drop(mapOf(DataFormat.PLAIN_TEXT to "https://example.invalid/a"))
        assertTold()
        assertFalse(dropped.isDropCompleted)
    }

    @Test
    fun `the web view's own menu is off`() {
        open(drawing("width=\"300\" height=\"200\""))
        assertFalse(fx { view.webView.isContextMenuEnabled })
    }

    @Test
    fun `a page that a drawing sends elsewhere closes the view once and opens nothing, also right after a click`() {
        open(drawing("width=\"300\" height=\"200\""))
        click()
        fx {
            view.show(
                FigureContent(
                    "<div><svg width=\"300\" height=\"200\"></svg>" +
                        "<meta http-equiv=\"refresh\" content=\"0;url=data:text/html,elsewhere\"></div>",
                    FigureKind.DRAWING,
                    false,
                ),
            )
        }
        runCatching { page.until { calls.isNotEmpty() } }
        assertEquals(listOf("close"), calls)
        // That page goes on to a third one.
        fx { view.webView.engine.load("data:text/html,again") }
        page.until { fx { view.webView.engine.location } == "data:text/html,again" }
        assertEquals(listOf("close"), fx { calls.toList() })
    }
}
