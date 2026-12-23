package dev.sluide.editors.preview

import javafx.event.Event
import javafx.event.EventHandler
import javafx.geometry.Point2D
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.paint.Color
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Who gets the keys and the clicks while a figure of a preview view is maximized, and afterwards (ADR 0219). Needs a
 * display: the focus of a scene, real mouse and key events.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class FigureLinkFocusUiTest : MaximizedFigureTestBase() {
    @Start
    fun start(stage: Stage) = showScene(stage)

    @Test
    fun `typing keeps the focus in the source, through updates and when the view closes`() {
        show(diagram("a", drawing("red")), mode = PreviewMode.SPLIT)
        val page = maximize()
        fx { view.source.focusText() }
        val focused = fx { container.scene.focusOwner }

        edit("one", diagram("b", drawing("blue")))
        page.await(Color.BLUE)
        assertSame(focused, fx { container.scene.focusOwner })

        edit("two", "")
        awaitClosed()
        assertSame(focused, fx { container.scene.focusOwner })
        assertNotSame(view.webView, focused)
    }

    @Test
    fun `it opens with the focus and gives it to the document when it closes`() {
        show(image("one"))
        val closings =
            listOf<(FiguresPage) -> Unit>(
                { page -> fx { Event.fireEvent(page.web, keyPress(KeyCode.ESCAPE, shortcut = false)) } },
                { fx { assertNotNull(open).closeButton.fire() } },
                {
                    edit("one", "")
                    awaitClosed()
                },
            )
        for ((i, close) in closings.withIndex()) {
            val page = maximize()
            assertTrue(fx { page.web.isFocused }, "$i: open")
            assertFalse(fx { view.webView.isFocusTraversable }, "$i: open")
            close(page)
            assertNull(open)
            assertTrue(fx { view.webView.isFocused }, "$i: closed")
            assertTrue(fx { view.webView.isFocusTraversable }, "$i: closed")
        }
    }

    @Test
    fun `Tab does not reach the document while a figure is maximized, and does afterwards`() {
        show(image("one"))
        val other = Button("other")
        fx { container.children += other }

        fun reachedByTab(from: Node) =
            listOf(false, true).any { shift ->
                fx {
                    from.requestFocus()
                    Event.fireEvent(from, keyPress(KeyCode.TAB, shift = shift, shortcut = false))
                }
                document.settle()
                fx { view.webView.isFocused }
            }

        val page = maximize()
        assertFalse(reachedByTab(page.web), "from the figure")
        assertFalse(reachedByTab(other), "from beside the preview")
        assertNotNull(open)
        fx { view.figures.close() }
        assertTrue(reachedByTab(other), "closed")
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `a double-click on the icon opens the figure as a click does`(onClose: Boolean) {
        // As wide in the document as maximized, so that the icon's place is on the figure.
        show(image("one", width = 600, height = 500))
        document.moveTo("#one")
        val icon = assertNotNull(document.icon())
        document.clickAt(icon.x, icon.y)
        val page = awaitOpen()
        val shown = assertNotNull(open)
        // What is under the pointer now: the figure, or Close if the document's is at its top.
        val (target, point) =
            fx {
                val pointer = view.webView.localToScene(icon.x, icon.y)
                val web = page.web.sceneToLocal(pointer)
                if (onClose) shown.closeButton to Point2D(5.0, 5.0) else page.web to web
            }
        if (!onClose) {
            val figure = page.box(FIGURE)
            assertTrue(point.x in figure.left..figure.right && point.y in figure.top..figure.bottom, "$point $figure")
        }

        fun click(count: Int) =
            fx {
                for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                    // Closed by the release: nothing there to click.
                    if (target.scene != null) target.fireMouseAt(type, point.x, point.y, MouseButton.PRIMARY, count)
                }
            }
        // The figure is under the pointer now: JavaFX says so with an event made from the last one, that of the click.
        fx { target.fireMouseAt(MouseEvent.MOUSE_ENTERED, point.x, point.y, MouseButton.PRIMARY, 1) }
        click(2)
        page.settle()
        assertSame(shown, open)
        assertTrue(fx { shown.zoom.fit })

        // The next one counts, and its second click too.
        click(1)
        page.settle()
        if (onClose) {
            assertNull(open)
        } else {
            assertFalse(fx { shown.zoom.fit })
            click(2)
            page.settle()
            assertTrue(fx { shown.zoom.fit })
        }
    }

    @Test
    fun `closed with the button while the source has the focus, the source keeps it`() {
        show(image("one"), mode = PreviewMode.SPLIT)
        maximize()
        fx { view.source.focusText() }
        val focused = fx { container.scene.focusOwner }
        fx { assertNotNull(open).closeButton.fire() }
        assertNull(open)
        assertSame(focused, fx { container.scene.focusOwner })
    }

    @Test
    fun `asked for the focus the preview gives it to the maximized figure`() {
        show(image("one"))
        val other = Button("other")
        fx { container.children += other }

        fun focusedAfter(ask: () -> Unit): Node? {
            fx { other.requestFocus() }
            fx { ask() }
            return fx { container.scene.focusOwner }
        }

        val page = maximize()
        assertEquals(page.web, focusedAfter(view::focus))
        assertEquals(page.web, focusedAfter(view::focusText))
        fx { view.figures.close() }
        assertEquals(view.webView, focusedAfter(view::focus))
        assertEquals(view.webView, focusedAfter(view::focusText))
        fx { view.mode.set(PreviewMode.SPLIT) }
        assertEquals(view.sourceArea, focusedAfter(view::focusText))
    }

    @Test
    fun `Escape ends in the view`() {
        show(image("one"))
        val page = maximize()
        var outside = 0
        val handler = EventHandler<KeyEvent> { outside++ }
        fx { container.addEventHandler(KeyEvent.KEY_PRESSED, handler) }
        fx { Event.fireEvent(page.web, keyPress(KeyCode.ESCAPE, shortcut = false)) }
        assertNull(open)
        assertEquals(0, outside)
    }
}
