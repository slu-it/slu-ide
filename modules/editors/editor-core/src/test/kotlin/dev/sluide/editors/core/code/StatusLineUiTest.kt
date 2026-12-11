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
import javafx.scene.control.Button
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
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContentEquals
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
    ): CodeView = open(robot, text.toByteArray(), host)

    /** A view of a file with the [bytes], as [open] does. */
    private fun open(
        robot: FxRobot,
        bytes: ByteArray,
        host: FileViewHost? = host(),
    ): CodeView {
        val file = dir.resolve("file${opened.size}.txt").apply { writeBytes(bytes) }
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

    /** The one menu showing, `null` if none. */
    private fun shownMenu(): ContextMenu? =
        fx { Window.getWindows().filterIsInstance<ContextMenu>().singleOrNull { it.isShowing } }

    /** Moves the focus to the text field above the views, as before a click on the status line. */
    private fun focusField(robot: FxRobot) = robot.interact { field.requestFocus() }

    private fun button(
        view: CodeView,
        selector: String,
        text: String? = null,
    ): Button =
        fx {
            view.node
                .lookupAll(selector)
                .filterIsInstance<Button>()
                .single { text == null || it.text == text }
        }

    private fun fireItem(
        robot: FxRobot,
        menu: ContextMenu?,
    ) = robot.interact {
        assertNotNull(menu).items.single().fire()
        // A click on an item closes its menu; firing it does not.
        menu.hide()
    }

    private val windows1252 = "Gr\u00fc\u00dfe\r\n".toByteArray(Charsets.ISO_8859_1)

    /**
     * Asserts that [menu] opened just above [item] with its right edge at the item's, so that at the right end of the
     * line it stays inside the window.
     */
    private fun assertOpensAboveRightAligned(
        menu: ContextMenu,
        item: Node,
    ) {
        val (content, anchor) =
            fx {
                val node = menu.skin.node
                node.localToScreen(node.layoutBounds) to item.localToScreen(item.layoutBounds)
            }
        assertEquals(anchor.maxX, content.maxX, 1.0, "the menu's right edge is the item's")
        assertEquals(anchor.minY, content.maxY, 1.0, "the menu ends where the item starts")
    }

    @Test
    fun `the encoding item of a Windows-1252 file converts it to UTF-8 from a menu and follows the banner too`(
        robot: FxRobot,
    ) {
        val view = open(robot, windows1252)
        val encoding = assertNotNull(item(view, "status-encoding"))
        assertEquals("Windows-1252", text(view, "status-encoding"))
        assertEquals(Cursor.HAND, fx { encoding.cursor })

        focusField(robot)
        click(robot, encoding)
        val menu = assertNotNull(shownMenu())
        assertEquals(listOf("Convert to UTF-8"), fx { menu.items.map { it.text } })
        assertOpensAboveRightAligned(menu, encoding)
        assertFalse(fx { menu.items.single().isDisable })
        fireItem(robot, menu)

        assertEquals("UTF-8", text(view, "status-encoding"))
        assertTrue(fx { view.dirty.get() })
        assertTrue(focused(view), "the focus goes back to the text")
        assertNull(fx { encoding.cursor }, "nothing to click on a UTF-8 file")
        click(robot, encoding)
        assertNull(shownMenu(), "a UTF-8 file has no menu")

        val other = open(robot, windows1252)
        assertEquals("Windows-1252", text(other, "status-encoding"))
        robot.interact { button(other, ".encoding-banner .button").fire() }
        assertEquals("UTF-8", text(other, "status-encoding"), "after the banner's button")
    }

    @Test
    fun `the encoding item follows a save and a reload, and its menu is disabled while the view is locked`(
        robot: FxRobot,
    ) {
        val view = open(robot, windows1252)
        val encoding = assertNotNull(item(view, "status-encoding"))
        val lock = fx { view.extensible.readOnlyLock() }
        focusField(robot)
        click(robot, encoding)
        assertTrue(fx { assertNotNull(shownMenu()).items.single().isDisable }, "as the banner's button")
        robot.interact { shownMenu()?.hide() }
        robot.interact { lock.close() }

        robot.interact { button(view, ".encoding-banner .button").fire() }
        robot.interact { view.save() }
        assertEquals("UTF-8", text(view, "status-encoding"))
        robot.interact { view.reload() }
        assertEquals("UTF-8", text(view, "status-encoding"), "the file is UTF-8 on disk now")
    }

    @Test
    fun `a file that is no encoding shows Invalid UTF-8 with a tooltip and opens no menu`(robot: FxRobot) {
        val view = open(robot, "a\u00e4".toByteArray(Charsets.ISO_8859_1) + 0x81.toByte())
        val encoding = assertNotNull(item(view, "status-encoding"))

        assertEquals("Invalid UTF-8", text(view, "status-encoding"))
        assertEquals(
            "The file is not valid UTF-8 nor Windows-1252; it is shown read-only.",
            fx { encoding.tooltip?.text },
        )
        assertNull(fx { encoding.cursor })
        click(robot, encoding)
        assertNull(shownMenu())
    }

    @Test
    fun `the line endings item converts a CRLF file to LF from a menu, saves it so, and a reload drops it`(
        robot: FxRobot,
    ) {
        val view = open(robot, "a\r\nb\r\n")
        val file = dir.resolve("file0.txt")
        val endings = assertNotNull(item(view, "status-line-endings"))
        assertEquals("CRLF", text(view, "status-line-endings"))
        assertEquals(Cursor.HAND, fx { endings.cursor })

        focusField(robot)
        click(robot, endings)
        val menu = assertNotNull(shownMenu())
        assertEquals(listOf("Convert to LF"), fx { menu.items.map { it.text } })
        assertOpensAboveRightAligned(menu, endings)
        fireItem(robot, menu)
        assertEquals("LF", text(view, "status-line-endings"))
        assertTrue(fx { view.dirty.get() })
        assertTrue(focused(view))

        robot.interact { view.save() }
        assertContentEquals("a\nb\n".toByteArray(), file.readBytes())
        assertFalse(fx { view.dirty.get() })
        click(robot, endings)
        assertEquals(listOf("Convert to CRLF"), fx { assertNotNull(shownMenu()).items.map { it.text } })
        fireItem(robot, shownMenu())
        assertEquals("CRLF", text(view, "status-line-endings"))
        assertTrue(fx { view.dirty.get() })

        // The file changed on disk: the view's conversion is dropped with the text it was for.
        file.writeBytes("a\nb\nc\n".toByteArray())
        robot.interact { view.reload() }
        robot.interact { button(view, ".editor-banner .button", "Reload").fire() }
        assertEquals("LF", text(view, "status-line-endings"))
        assertFalse(fx { view.dirty.get() })
    }

    @Test
    fun `an LF file offers CRLF, a move keeps the conversion, and the menu is disabled while read-only`(
        robot: FxRobot,
    ) {
        val view = open(robot, "a\nb\n")
        val endings = assertNotNull(item(view, "status-line-endings"))
        assertEquals("LF", text(view, "status-line-endings"))
        click(robot, endings)
        assertEquals(listOf("Convert to CRLF"), fx { assertNotNull(shownMenu()).items.map { it.text } })
        fireItem(robot, shownMenu())

        val moved = dir.resolve("moved.txt")
        robot.interact { view.moved(moved) }
        assertEquals("CRLF", text(view, "status-line-endings"))
        assertTrue(fx { view.dirty.get() })
        robot.interact { view.save() }
        assertContentEquals("a\r\nb\r\n".toByteArray(), moved.readBytes())

        val lock = fx { view.extensible.readOnlyLock() }
        click(robot, endings)
        assertTrue(fx { assertNotNull(shownMenu()).items.single().isDisable })
        robot.interact { shownMenu()?.hide() }
        robot.interact { lock.close() }

        val invalid = open(robot, "a".toByteArray() + 0x81.toByte())
        click(robot, assertNotNull(item(invalid, "status-line-endings")))
        assertTrue(fx { assertNotNull(shownMenu()).items.single().isDisable }, "an invalid file is read-only")
    }

    @Test
    fun `only a primary click opens the menus and it is the item's alone, whose tooltips say what a click does`(
        robot: FxRobot,
    ) {
        val view = open(robot, windows1252)
        val encoding = assertNotNull(item(view, "status-encoding"))
        val endings = assertNotNull(item(view, "status-line-endings"))
        assertEquals("Click to convert the file to UTF-8", fx { encoding.tooltip?.text })
        assertEquals("Click to convert the line endings", fx { endings.tooltip?.text })
        assertEquals(fx { encoding.prefWidth(-1.0) }, fx { encoding.minWidth(-1.0) }, "metrics never shrink")
        assertEquals(fx { endings.prefWidth(-1.0) }, fx { endings.minWidth(-1.0) }, "metrics never shrink")

        for (item in listOf(encoding, endings)) {
            click(robot, item, MouseButton.SECONDARY)
            assertNull(shownMenu(), "a right-click opens no menu")
        }
        val beyond = mutableListOf<MouseEvent>()
        robot.interact { views.addEventHandler(MouseEvent.MOUSE_CLICKED) { beyond += it } }
        for (item in listOf(encoding, endings)) {
            click(robot, item)
            robot.interact { shownMenu()?.hide() }
        }
        assertEquals(emptyList(), beyond, "the click is the item's alone")

        val lock = fx { view.extensible.readOnlyLock() }
        assertEquals("The file is read-only, so it cannot be converted.", fx { encoding.tooltip?.text })
        assertEquals(
            "The file is read-only, so its line endings cannot be converted.",
            fx { endings.tooltip?.text },
        )
        robot.interact { lock.close() }
        assertEquals("Click to convert the file to UTF-8", fx { encoding.tooltip?.text })
    }

    @Test
    fun `the tooltips of a UTF-8 file's encoding and of an invalid file's line endings say what holds`(robot: FxRobot) {
        val utf8 = open(robot, "a\n")
        assertNull(fx { item(utf8, "status-encoding")?.tooltip }, "nothing to click on")
        val invalid = open(robot, "a".toByteArray() + 0x81.toByte())
        assertEquals(
            "The file is read-only, so its line endings cannot be converted.",
            fx { item(invalid, "status-line-endings")?.tooltip?.text },
        )
    }

    @Test
    fun `a closed view's encoding and line endings items leave the line and stop following the file`(robot: FxRobot) {
        val view = open(robot, windows1252)
        val file = dir.resolve("file0.txt")
        val encoding = assertNotNull(item(view, "status-encoding"))
        val endings = assertNotNull(item(view, "status-line-endings"))
        robot.interact {
            view.dispose()
            opened -= view
        }
        assertTrue(fx { encoding.parent == null && endings.parent == null })

        file.writeBytes("a\nb\n".toByteArray())
        robot.interact { view.reload() }
        val lock = fx { view.extensible.readOnlyLock() }
        assertEquals("Windows-1252", fx { encoding.text })
        assertEquals("CRLF", fx { endings.text })
        assertEquals("Click to convert the file to UTF-8", fx { encoding.tooltip?.text })
        robot.interact { lock.close() }
    }

    @Test
    fun `a menu of the status line closes with its view`(robot: FxRobot) {
        val view = open(robot, "a\r\n")
        click(robot, assertNotNull(item(view, "status-line-endings")))
        assertNotNull(shownMenu())

        robot.interact {
            view.dispose()
            opened -= view
        }

        assertNull(shownMenu())
    }

    private fun CodeView.statusLineShown() =
        node.lookup(".code-status-bar")?.let { it.isVisible && it.isManaged } == true
}
