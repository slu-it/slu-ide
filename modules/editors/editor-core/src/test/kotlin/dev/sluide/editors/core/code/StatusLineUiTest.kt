package dev.sluide.editors.core.code

import dev.sluide.editors.core.CodeEditor
import dev.sluide.editors.core.CodeEditors
import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.StatusLineChoices
import dev.sluide.editors.core.StatusMetric
import dev.sluide.editors.core.StatusZone
import dev.sluide.editors.core.WindowServices
import javafx.collections.FXCollections
import javafx.collections.ObservableSet
import javafx.collections.SetChangeListener
import javafx.event.Event
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.scene.control.CheckMenuItem
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.PickResult
import javafx.scene.layout.HBox
import javafx.scene.layout.HBox.setHgrow
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.Callable
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The core items of a file editor's status line in a real [CodeView]: caret position, characters and lines, the click
 * on the caret position and the menu of the user's choices. Needs a display: the items follow the area's caret,
 * selection and text, a click and a right-click are routed through the scene, the menu is a popup. The texts and the
 * layout are `StatusLineItemsTest`'s and `StatusLineTest`'s.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class StatusLineUiTest {
    @TempDir
    lateinit var dir: Path

    /** Where the focus is before a click on the status line. */
    private lateinit var field: TextField
    private val views = HBox()
    private val opened = mutableListOf<CodeView>()
    private val editors = mutableListOf<CodeEditor>()

    @Start
    fun start(stage: Stage) {
        field = TextField()
        stage.scene = Scene(VBox(field, views), 900.0, 300.0)
        stage.show()
    }

    @AfterEach
    fun tearDown(robot: FxRobot) {
        robot.interact {
            Window.getWindows().filterIsInstance<ContextMenu>().forEach { it.hide() }
            opened.forEach { it.dispose() }
            editors.forEach { it.dispose() }
        }
    }

    /** A host of a window whose services hold [choices], none without. */
    private fun host(choices: StatusLineChoices? = null) =
        object : FileViewHost {
            private val services =
                WindowServices().apply { choices?.let { register(StatusLineChoices::class.java, it) } }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    /** Choices that count the listeners on their set, to see a disposed view stop following them. */
    private class CountingChoices : StatusLineChoices {
        var listeners = 0
        private val set = FXCollections.observableSet<StatusMetric>()
        override val hidden: ObservableSet<StatusMetric> =
            object : ObservableSet<StatusMetric> by set {
                override fun addListener(listener: SetChangeListener<in StatusMetric>?) {
                    listeners++
                    set.addListener(listener)
                }

                override fun removeListener(listener: SetChangeListener<in StatusMetric>?) {
                    listeners--
                    set.removeListener(listener)
                }
            }
    }

    /** A view of [text] in a file of its own, shown beside the others, with [host] unless `null`. */
    private fun open(
        robot: FxRobot,
        text: String,
        host: FileViewHost? = host(),
    ): CodeView {
        val file = dir.resolve("file${opened.size}.txt").apply { writeText(text) }
        val view = WaitForAsyncUtils.asyncFx<CodeView> { DefaultTextFileViewer().open(file) as CodeView }.get()
        opened += view
        robot.interact {
            setHgrow(view.node, Priority.ALWAYS)
            views.children += view.node
            view.host = host
        }
        return view
    }

    private fun item(
        view: CodeView,
        styleClass: String,
    ): Label? = view.node.lookup(".$styleClass") as Label?

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get()

    /** The text of the item, `null` while it is not shown. */
    private fun text(
        view: CodeView,
        styleClass: String,
    ): String? = fx { item(view, styleClass)?.takeIf { it.isVisible }?.text }

    private fun focused(view: CodeView) = fx { view.area.scene.focusOwner === view.area }

    /** Fires a click of [button] at the centre of [node], as a pointer there would. */
    private fun click(
        robot: FxRobot,
        node: Node,
        button: MouseButton = MouseButton.PRIMARY,
    ) = robot.interact {
        val centre = node.localToScene(node.layoutBounds.centerX, node.layoutBounds.centerY)
        val screen = node.localToScreen(node.layoutBounds.centerX, node.layoutBounds.centerY)
        for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            Event.fireEvent(
                node,
                MouseEvent(
                    type,
                    centre.x,
                    centre.y,
                    screen.x,
                    screen.y,
                    button,
                    1,
                    false,
                    false,
                    false,
                    false,
                    type == MouseEvent.MOUSE_PRESSED && button == MouseButton.PRIMARY,
                    false,
                    type == MouseEvent.MOUSE_PRESSED && button == MouseButton.SECONDARY,
                    true,
                    false,
                    true,
                    PickResult(node, centre.x, centre.y),
                ),
            )
        }
    }

    /** Right-clicks [node] and returns the menu that opened, if any. */
    private fun menuOf(
        robot: FxRobot,
        node: Node,
    ): ContextMenu? {
        robot.interact {
            val centre = node.localToScene(node.layoutBounds.centerX, node.layoutBounds.centerY)
            val screen = node.localToScreen(node.layoutBounds.centerX, node.layoutBounds.centerY)
            Event.fireEvent(
                node,
                ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    centre.x,
                    centre.y,
                    screen.x,
                    screen.y,
                    false,
                    PickResult(node, centre.x, centre.y),
                ),
            )
        }
        return fx { Window.getWindows().filterIsInstance<ContextMenu>().singleOrNull { it.isShowing } }
    }

    @Test
    fun `a hosted file view shows caret, characters and lines, following caret, selection and edits until closed`(
        robot: FxRobot,
    ) {
        val view = open(robot, "one\ntwo\tx\n", host = null)
        assertFalse(fx { view.statusLineShown() }, "no line before the view has a host")

        robot.interact { view.host = host() }
        assertEquals("Ln 1, Col 1", text(view, "status-caret"))
        assertEquals("10 chars", text(view, "status-characters"))
        assertEquals("3 lines", text(view, "status-lines"))
        val caret = assertNotNull(item(view, "status-caret"))
        assertEquals("Go to Line (${GoToLine.KEYS.displayText})", fx { caret.tooltip?.text })
        assertEquals(Cursor.HAND, fx { caret.cursor })
        val characters = assertNotNull(item(view, "status-characters"))
        assertEquals(fx { characters.prefWidth(-1.0) }, fx { characters.minWidth(-1.0) }, "metrics never shrink")
        robot.interact { view.host = host(CountingChoices().apply { hidden += StatusMetric.LINES }) }
        assertEquals("3 lines", text(view, "status-lines"), "a later host's choices change nothing")

        robot.interact { view.area.moveTo(9) }
        assertEquals("Ln 2, Col 6", text(view, "status-caret"), "a tab is one column")
        robot.interact { view.area.selectRange(2, 6) }
        assertEquals("4 of 10 chars", text(view, "status-characters"))
        assertEquals("Ln 2, Col 3", text(view, "status-caret"))
        robot.interact { view.area.replaceSelection("\n\n") }
        assertEquals("8 chars", text(view, "status-characters"))
        assertEquals("4 lines", text(view, "status-lines"))
        assertEquals("Ln 3, Col 1", text(view, "status-caret"))
        robot.interact { view.area.replaceText("x") }
        assertEquals("1 char", text(view, "status-characters"))
        assertEquals("1 line", text(view, "status-lines"))
        // The area puts the caret behind an inserted text: one inserted before the caret, as long as the part behind
        // it, leaves the caret and the selection where they were.
        robot.interact { view.area.insertText(0, "y") }
        assertEquals("Ln 1, Col 2", text(view, "status-caret"))
        assertEquals("2 chars", text(view, "status-characters"), "an edit that keeps the selection")

        val items = listOf("status-caret", "status-characters", "status-lines").map { assertNotNull(item(view, it)) }
        robot.interact {
            view.dispose()
            opened -= view
            // The caret moves to the next line, its column, the length and the selection change.
            view.area.insertText(0, "\n")
        }
        assertEquals(listOf("Ln 1, Col 2", "2 chars", "1 line"), fx { items.map { it.text } }, "a closed view's stay")
        robot.interact { view.area.moveTo(3) }
        assertEquals("Ln 1, Col 2", fx { items[0].text }, "also when only the column changes")
        assertTrue(fx { items.all { it.parent == null } }, "and leave the line")
    }

    @Test
    fun `clicking the caret position asks for the line as Shortcut+G does, goes there and focuses the text`(
        robot: FxRobot,
    ) {
        val view = open(robot, "one\ntwo\nthree\n")
        val asked = mutableListOf<String>()
        robot.interact {
            view.goToLine.ask = { current -> asked.add(current).let { "3:2" } }
            view.area.moveTo(5)
            field.requestFocus()
        }

        val caret = assertNotNull(item(view, "status-caret"), "the item status-caret")
        click(robot, caret, MouseButton.SECONDARY)
        assertEquals(emptyList(), asked, "a right-click is no Go to Line")
        val beyond = mutableListOf<MouseEvent>()
        robot.interact { views.addEventHandler(MouseEvent.MOUSE_CLICKED) { beyond += it } }

        click(robot, caret)

        assertEquals(emptyList(), beyond, "the click is the caret position's alone")
        assertEquals(listOf("2:2"), asked)
        assertEquals("Ln 3, Col 2", text(view, "status-caret"))
        assertTrue(focused(view), "the text has the focus")
    }

    @Test
    fun `cancelling Go to Line from the caret position leaves the caret and focuses the text`(robot: FxRobot) {
        val view = open(robot, "one\ntwo\n")
        robot.interact {
            view.goToLine.ask = { null }
            field.requestFocus()
        }

        click(robot, assertNotNull(item(view, "status-caret"), "the item status-caret"))

        assertEquals("Ln 1, Col 1", text(view, "status-caret"))
        assertTrue(focused(view))
    }

    @Test
    fun `unchecking a metric in the line's menu hides it in every view sharing the choices, until disposed`(
        robot: FxRobot,
    ) {
        val choices = CountingChoices()
        val first = open(robot, "one\n", host(choices))
        val second = open(robot, "two\n", host(choices))
        robot.interact { first.area.requestFocus() }

        val lines = assertNotNull(item(first, "status-lines"), "the item status-lines")
        val beyond = mutableListOf<ContextMenuEvent>()
        robot.interact { views.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED) { beyond += it } }
        val menu = assertNotNull(menuOf(robot, lines), "a menu opened")
        assertEquals(emptyList(), beyond, "the right-click is the line's alone")
        val pointer = fx { lines.localToScreen(lines.layoutBounds.centerX, lines.layoutBounds.centerY) }
        assertEquals(pointer.x, fx { menu.anchorX }, 2.0, "at the pointer's x")
        assertEquals(pointer.y, fx { menu.anchorY }, 2.0, "at the pointer's y")
        val items = menu.items.map { it as CheckMenuItem }
        assertEquals(
            listOf("Caret Position", "Words", "Characters", "Lines", "File Size", "Encoding", "Line Endings"),
            items.map { it.text },
        )
        assertTrue(items.all { it.isSelected }, "everything shown")
        // As the menu's skin does on a click (ContextMenuContent.MenuItemContainer.doSelect: setSelected(!isSelected),
        // then fire()).
        robot.interact {
            items[3].isSelected = false
            items[3].fire()
            // As a click on an item closes the menu.
            menu.hide()
        }
        assertEquals(setOf(StatusMetric.LINES), choices.hidden.toSet())
        assertEquals(null, text(first, "status-lines"))
        assertEquals(null, text(second, "status-lines"), "the other view too")
        assertEquals("4 chars", text(second, "status-characters"))
        assertTrue(focused(first), "the text keeps the focus")

        robot.interact { choices.hidden -= StatusMetric.LINES }
        assertEquals("2 lines", text(second, "status-lines"))
        val caret = assertNotNull(item(second, "status-caret"), "the item status-caret")
        val again = assertNotNull(menuOf(robot, caret), "the other view's menu")
        assertTrue((again.items[3] as CheckMenuItem).isSelected, "checked again")

        assertEquals(2, choices.listeners)
        robot.interact { again.hide() }
        val line = fx { lines.parent as StatusLine }
        // An item that keeps the line shown after the view's metrics leave it: a popup closes with its hidden owner.
        robot.interact { line.add(Label("kept"), StatusZone.PLACE) }
        val open = assertNotNull(menuOf(robot, lines), "the first view's menu again")
        assertSame(menu, open, "the same menu")
        robot.interact {
            first.dispose()
            second.dispose()
        }
        opened.clear()
        assertEquals(0, choices.listeners, "the shared choices keep no closed view")
        assertFalse(fx { open.isShowing }, "a closed view's menu closes")
        assertNull(menuOf(robot, line), "and opens no more on a right-click on the line")
        val never = open(robot, "three\n", host = null)
        robot.interact {
            never.dispose()
            opened -= never
            first.host = host(choices)
            never.host = host(choices)
        }
        assertEquals(0, choices.listeners, "nor one hosted after it was closed")
    }

    @Test
    fun `an embedded editor leaves its status line to the embedding view, which can hide the caret position`(
        robot: FxRobot,
    ) {
        val file = dir.resolve("embedded.txt").apply { writeText("one\n") }
        val own = WaitForAsyncUtils.asyncFx<CodeEditor> { CodeEditors.open(file, null) }.get()
        val embedded = fx { CodeEditors.open(file, null, ownStatusLine = false) }
        editors += listOf(own, embedded)
        robot.interact {
            views.children += listOf(own.node, embedded.node)
            own.host = host()
            embedded.host = host()
        }
        assertSame(own.statusLine, fx { own.node.lookup(".code-status-bar") }, "an editor of its own shows it")
        assertNull(fx { embedded.node.lookup(".code-status-bar") }, "the embedded editor does not")

        robot.interact { views.children.setAll(own.node, VBox(embedded.node, embedded.statusLine)) }
        val line = embedded.statusLine as Parent
        assertEquals("2 lines", fx { (line.lookup(".status-lines") as Label).text }, "where the view placed it")
        val caret = fx { line.lookup(".status-caret") }
        assertTrue(fx { caret.isVisible })

        robot.interact { embedded.statusLineCaretShown.set(false) }
        assertFalse(fx { caret.isVisible })
        robot.interact { embedded.statusLineCaretShown.set(true) }
        assertTrue(fx { caret.isVisible })
    }

    private fun CodeView.statusLineShown() =
        node.lookup(".code-status-bar")?.let { it.isVisible && it.isManaged } == true
}
