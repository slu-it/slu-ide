package dev.sluide.editors.markdown.tables.ui

import com.sun.javafx.stage.WindowHelper
import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.KotlinSampleViewer
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.core.press
import javafx.event.Event
import javafx.event.EventType
import javafx.geometry.Bounds
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.BorderPane
import javafx.scene.layout.GridPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.scene.paint.Paint
import javafx.stage.Popup
import javafx.stage.Screen
import javafx.stage.Stage
import javafx.stage.Window
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.lang.ref.WeakReference
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Insert Table popup ([showInsertTablePopup]) over a real code editor: it takes the focus and gives it back, its
 * keys come through the window as a real key's would, the pointer picks a size, and it paints the picked squares. The
 * size rules are `TableSizeTest`'s, the table it inserts `TableInsertTest`'s. Needs a display: the popup window, the
 * focus, the key routing from the owner window into the popup and the stylesheet's paint exist only on screen.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class InsertTablePopupUiTest {
    @TempDir
    lateinit var dir: Path

    private lateinit var container: BorderPane

    /** A toolbar button's stand-in: the anchor, which takes no focus. */
    private lateinit var anchor: Button

    /** Somewhere else to have the focus in, to see that the popup gives it to the editor. */
    private lateinit var other: TextField

    private lateinit var stage: Stage

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        container = BorderPane()
        anchor = Button("Table").apply { isFocusTraversable = false }
        other = TextField()
        stage.scene = Scene(container, 700.0, 400.0)
        stage.show()
    }

    private class Shown(
        val editor: ExtensibleCodeEditor,
        val area: CodeArea,
    )

    private fun host(extensions: CodeEditorExtensions) =
        object : FileViewHost {
            private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    /** A code editor of [text] with the caret at [caret] and the focus; the popup knows no language. */
    private fun show(
        robot: FxRobot,
        text: String,
        caret: Int,
    ): Shown {
        val file = dir.resolve("notes.kt").apply { writeText(text) }
        val view = fx<FileView> { KotlinSampleViewer().open(file) }
        var editor: ExtensibleCodeEditor? = null
        val extensions =
            CodeEditorExtensions().apply {
                add {
                    editor = it
                    null
                }
            }
        robot.interact {
            container.top = HBox(anchor, other)
            container.center = view.node
            view.host = host(extensions)
        }
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        robot.interact {
            area.requestFocus()
            area.moveTo(caret)
        }
        return Shown(checkNotNull(editor), area)
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    /** Windows of anchors the tests move, minimize or unfocus, so that the window of the editor stays as it is. */
    private val anchorWindows = mutableListOf<Stage>()

    @AfterEach
    fun closeAnchorWindows() {
        // Popups first: a window closed under a popup it owns crashes GTK's glass later (a freed native window).
        WaitForAsyncUtils
            .asyncFx {
                Window
                    .getWindows()
                    .filterIsInstance<Popup>()
                    .toList()
                    .forEach(Popup::hide)
                anchorWindows.forEach(Stage::close)
            }.get()
    }

    /** A button in a window of its own, placed at [x], [y] before it shows. */
    private fun anchorInWindow(
        x: Double = 100.0,
        y: Double = 100.0,
    ): Pair<Stage, Button> =
        fx {
            val button = Button("Table")
            val window =
                Stage().apply {
                    scene = Scene(StackPane(button), 100.0, 40.0)
                    this.x = x
                    this.y = y
                    show()
                }
            anchorWindows += window
            window to button
        }

    private fun open(
        robot: FxRobot,
        shown: Shown,
        at: Node = anchor,
    ) = robot.interact { showInsertTablePopup(shown.editor, at) }

    /** The popup while it shows. */
    private fun popup(): Popup? =
        fx {
            Window
                .getWindows()
                .filterIsInstance<Popup>()
                .singleOrNull { it.isShowing && it.scene.lookup(".insert-table-grid") != null }
        }

    /** The grid of squares; not changed after the popup is built, so any thread reads it. */
    private fun Popup.grid(): GridPane = scene.lookup(".insert-table-grid") as GridPane

    private fun Popup.size(): String = fx { (scene.lookup(".insert-table-size") as Label).text }

    private fun Popup.square(
        column: Int,
        row: Int,
    ): Region =
        grid().children.single {
            GridPane.getColumnIndex(it) == column && GridPane.getRowIndex(it) == row
        } as Region

    /** A mouse event of [type] with [button] at the middle of [node], as the pointer makes it. */
    private fun mouse(
        robot: FxRobot,
        node: Node,
        type: EventType<MouseEvent>,
        button: MouseButton = MouseButton.PRIMARY,
    ) = robot.interact {
        val bounds = node.boundsInLocal
        val x = bounds.centerX
        val y = bounds.centerY
        val screen = node.localToScreen(x, y)
        val scene = node.localToScene(x, y)
        Event.fireEvent(
            node,
            MouseEvent(
                type,
                scene.x,
                scene.y,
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
                false,
                false,
                true,
                null,
            ),
        )
    }

    private fun click(
        robot: FxRobot,
        node: Node,
        button: MouseButton = MouseButton.PRIMARY,
    ) {
        mouse(robot, node, MouseEvent.MOUSE_PRESSED, button)
        mouse(robot, node, MouseEvent.MOUSE_RELEASED, button)
        mouse(robot, node, MouseEvent.MOUSE_CLICKED, button)
    }

    @Test
    fun `it opens below the anchor at 3 by 2 with the focus in its grid`(robot: FxRobot) {
        val shown = show(robot, "text", 4)

        open(robot, shown)

        val popup = assertNotNull(popup(), "the popup shows")
        assertEquals("3 × 2", popup.size())
        val grid = popup.grid()
        assertTrue(fx { grid.scene.focusOwner === grid }, "the grid has the popup's focus")
        assertEquals(100, fx { grid.children.size }, "10 × 10 squares")
        val bounds = fx { anchor.localToScreen(anchor.boundsInLocal) }
        assertEquals(bounds.maxY, fx { popup.y }, 1.0, "below the anchor")
        assertEquals(bounds.minX, fx { popup.x }, 1.0, "at its left edge")
    }

    @Test
    fun `without room below the anchor it opens above it, and left of it at the screen's right edge`(robot: FxRobot) {
        val shown = show(robot, "text", 4)
        val screen = Screen.getPrimary().visualBounds
        val (_, low) = anchorInWindow(screen.maxX - 100.0, screen.maxY - 40.0)

        open(robot, shown, low)

        val popup = assertNotNull(popup())
        val bounds = fx { low.localToScreen(low.boundsInLocal) }
        assertTrue(fx { popup.height } > screen.maxY - bounds.maxY, "the test needs a popup higher than the room below")
        // Windows sit on whole pixels, the anchor's button need not.
        assertEquals(bounds.minY, fx { popup.y + popup.height }, 2.0, "above the anchor")
        assertEquals(screen.maxX, fx { popup.x + popup.width }, 2.0, "at the screen's right edge")
    }

    @Test
    fun `opened from the menu, anchored at the text area, it opens at the caret`(robot: FxRobot) {
        val shown = show(robot, "one\ntwo\nthree", 9)

        open(robot, shown, shown.area)

        val popup = assertNotNull(popup())
        val caret = assertNotNull(fx { shown.editor.screenBounds(9) })
        assertEquals(caret.maxY, fx { popup.y }, 1.0)
        assertEquals(caret.minX, fx { popup.x }, 1.0)
    }

    @Test
    fun `opened from the menu with the caret out of view, it opens inside the text area's top left`(robot: FxRobot) {
        val shown = show(robot, "text", 4)
        // The editor as it answers for a caret scrolled out of view (screenBounds' contract).
        val scrolled =
            object : ExtensibleCodeEditor by shown.editor {
                override fun screenBounds(
                    start: Int,
                    end: Int,
                ): Bounds? = null
            }

        robot.interact { showInsertTablePopup(scrolled, shown.area) }

        val popup = assertNotNull(popup())
        val area = fx { shown.area.localToScreen(shown.area.boundsInLocal) }
        assertEquals(area.minY, fx { popup.y }, 1.0)
        assertEquals(area.minX, fx { popup.x }, 1.0)
    }

    @Test
    fun `the arrow keys change the size, Enter inserts it at the caret and gives the editor the focus`(robot: FxRobot) {
        val shown = show(robot, "text\n", 5)
        robot.interact { other.requestFocus() }
        open(robot, shown)
        val popup = assertNotNull(popup())

        // As the window dispatches a key: through the owner's focus owner, where the popup takes it first.
        robot.press(shown.area, KeyCode.RIGHT)
        robot.press(shown.area, KeyCode.DOWN)
        robot.press(shown.area, KeyCode.DOWN)
        assertEquals("4 × 4", popup.size())
        robot.press(shown.area, KeyCode.UP)
        robot.press(shown.area, KeyCode.LEFT)
        robot.press(shown.area, KeyCode.LEFT)
        assertEquals("2 × 3", popup.size())
        assertEquals(5, fx { shown.area.caretPosition }, "the arrows did not move the editor's caret")

        robot.press(shown.area, KeyCode.ENTER)

        assertNull(popup(), "closed")
        assertEquals(
            "text\n\n| Column 1 | Column 2 |\n| -------- | -------- |\n|          |          |\n" +
                "|          |          |\n|          |          |",
            fx { shown.area.text },
        )
        assertEquals("Column 1", fx { shown.area.selectedText })
        assertTrue(fx { shown.area.scene.focusOwner === shown.area }, "the editor has the focus back")
        assertTrue(fx { shown.editor.dirty.value }, "the user's edit")
    }

    @Test
    fun `Escape closes without inserting and gives the editor the focus, Tab does nothing`(robot: FxRobot) {
        val shown = show(robot, "text", 4)
        robot.interact { other.requestFocus() }
        open(robot, shown)
        val popup = assertNotNull(popup())

        robot.press(shown.area, KeyCode.TAB)
        robot.press(shown.area, KeyCode.TAB, shift = true)
        assertTrue(fx { popup.isShowing }, "Tab keeps it open")
        assertEquals("3 × 2", popup.size())
        assertTrue(fx { popup.grid().scene.focusOwner === popup.grid() }, "Tab keeps the focus in the grid")

        robot.press(shown.area, KeyCode.ESCAPE)

        assertNull(popup(), "closed")
        assertEquals("text", fx { shown.area.text })
        assertTrue(fx { shown.area.scene.focusOwner === shown.area }, "the editor has the focus back")
    }

    @Test
    fun `the pointer picks the size up to the square it is on, and a click inserts that size`(robot: FxRobot) {
        val shown = show(robot, "", 0)
        open(robot, shown)
        val popup = assertNotNull(popup())

        mouse(robot, popup.square(column = 1, row = 0), MouseEvent.MOUSE_ENTERED)
        assertEquals("2 × 1", popup.size())
        click(robot, popup.square(column = 1, row = 0), MouseButton.SECONDARY)
        assertEquals("", fx { shown.area.text }, "another button inserts nothing")

        click(robot, popup.square(column = 0, row = 1))

        assertNull(popup(), "closed")
        assertEquals("| Column 1 |\n| -------- |\n|          |\n|          |", fx { shown.area.text })
    }

    @Test
    fun `a press outside closes it without inserting and still reaches the window beneath`(robot: FxRobot) {
        val shown = show(robot, "text", 4)
        var pressed = 0
        robot.interact { shown.area.addEventHandler(MouseEvent.MOUSE_PRESSED) { pressed++ } }
        open(robot, shown)
        assertNotNull(popup())

        mouse(robot, shown.area, MouseEvent.MOUSE_PRESSED)

        assertNull(popup(), "closed")
        assertEquals(1, pressed)
        assertEquals("text", fx { shown.area.text })
    }

    @ParameterizedTest
    @ValueSource(strings = ["moved right", "moved down", "minimized", "focus lost"])
    fun `the window moving, minimizing or losing the focus closes it without inserting`(
        change: String,
        robot: FxRobot,
    ) {
        val shown = show(robot, "text", 4)
        val (window, button) = anchorInWindow()
        open(robot, shown, button)
        assertNotNull(popup())

        robot.interact {
            when (change) {
                "moved right" -> window.x += 20.0
                "moved down" -> window.y += 20.0
                "minimized" -> window.isIconified = true
                else -> setFocused(window, false)
            }
        }

        assertNull(popup(), change)
        assertEquals("text", fx { shown.area.text })
    }

    @Test
    fun `the window getting the focus back keeps it open`(robot: FxRobot) {
        val shown = show(robot, "text", 4)
        val (window, button) = anchorInWindow()
        robot.interact { setFocused(window, false) }
        open(robot, shown, button)
        assertNotNull(popup())

        robot.interact { setFocused(window, true) }

        assertNotNull(popup(), "still open")
    }

    /**
     * Sets [window]'s focus as the toolkit does for a real focus change (`WindowPeerListener.changedFocused` calls the
     * same helper): `Window.focused` has no public setter (internal API; the tests run on the class path), and the
     * sandbox's display has no window manager to move the focus to another window.
     */
    private fun setFocused(
        window: Window,
        focused: Boolean,
    ) = WindowHelper.setFocused(window, focused)

    @Test
    fun `it closes also after its editor left the window`(robot: FxRobot) {
        val shown = show(robot, "text", 4)
        open(robot, shown)
        val popup = assertNotNull(popup())
        robot.interact { container.center = null }
        assertNull(fx { shown.editor.popupOwner }, "the test needs the text area out of its scene")

        // As the window dispatches a key: the popup takes it first.
        robot.press(container, KeyCode.ESCAPE)

        assertFalse(fx { popup.isShowing })
    }

    @Test
    fun `once closed it is let go, the window keeps no listener of it`(robot: FxRobot) {
        val shown = show(robot, "text", 4)
        val shownPopup = showAndForget(robot, shown)
        robot.press(shown.area, KeyCode.ESCAPE)
        assertNull(popup(), "closed")

        // Poll with a deadline: one System.gc() is only a request.
        val deadline = System.nanoTime() + 5_000_000_000
        while (shownPopup.get() != null && System.nanoTime() < deadline) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(shownPopup.get())
    }

    /** Shows a popup for [shown] at the anchor, in a function of its own so that no local slot keeps it reachable. */
    private fun showAndForget(
        robot: FxRobot,
        shown: Shown,
    ): WeakReference<InsertTablePopup> {
        var made: WeakReference<InsertTablePopup>? = null
        robot.interact {
            val popup = InsertTablePopup(shown.editor)
            popup.show(anchor)
            made = WeakReference(popup)
        }
        return checkNotNull(made)
    }

    @Test
    fun `it does not open at an anchor in no shown window`(robot: FxRobot) {
        val shown = show(robot, "text", 4)
        val hidden = fx { Stage() }

        robot.interact {
            showInsertTablePopup(shown.editor, Button("detached"))
            showInsertTablePopup(shown.editor, Button("in a scene without a window").also { Scene(StackPane(it)) })
            showInsertTablePopup(
                shown.editor,
                Button("in a window not shown").also { hidden.scene = Scene(StackPane(it)) },
            )
        }

        assertNull(popup())
    }

    @Test
    fun `it does not open while the editor cannot be edited`(robot: FxRobot) {
        val shown = show(robot, "text", 4)
        val lock = fx { shown.editor.lock() }

        open(robot, shown)

        assertNull(popup())
        robot.interact { lock.close() }
        open(robot, shown)
        assertNotNull(popup(), "it opens again once the editor can be edited")
    }

    /** The colour [expression] has under a root styled [rootStyle], evaluated by Modena in a scene of its own. */
    private fun colour(
        rootStyle: String,
        expression: String,
    ): Paint =
        fx {
            val probe = Region().apply { style = "-fx-background-color: $expression;" }
            Scene(StackPane(probe).apply { style = rootStyle })
            probe.applyCss()
            probe.background.fills
                .single()
                .fill
        }

    @Test
    fun `the popup is a little brighter than the panes and paints the picked squares in the accent, dark and light`(
        robot: FxRobot,
    ) {
        val shown = show(robot, "text", 4)
        open(robot, shown)
        val popup = assertNotNull(popup())
        // The tests' scenes have no theme.css: its tints are set on the popup's root as theme.css sets them on `.root`.
        val themes =
            mapOf(
                // Keep in sync with theme.css's dark `.root` (modules/settings).
                "dark" to "-fx-base: #3c3f41; -fx-background: #2b2b2b; -fx-accent: #2f65ca;",
                // Light is Modena as it is.
                "light" to "-fx-base: #ececec; -fx-background: derive(-fx-base, 26.4%); -fx-accent: #0096c9;",
            )

        for ((theme, tints) in themes) {
            val (fill, picked, unpicked) =
                fx {
                    popup.scene.root.style = tints
                    popup.scene.root.applyCss()
                    Triple(
                        (popup.scene.lookup(".insert-table-popup") as Region).background.fills.map { it.fill },
                        popup
                            .square(2, 1)
                            .background.fills
                            .map { it.fill },
                        popup
                            .square(3, 1)
                            .background.fills
                            .map { it.fill },
                    )
                }
            assertEquals(listOf(colour(tints, "derive(-fx-background, 8%)")), fill, "$theme: the popup's fill")
            assertEquals(colour(tints, "-fx-background"), unpicked.last(), "$theme: an unpicked square is the pane's")
            assertEquals(colour(tints, "-fx-accent"), picked.first(), "$theme: a picked square is the accent")
            assertNotEquals(picked, unpicked, theme)
        }
        assertEquals(0.7, fx { popup.scene.lookup(".insert-table-hint").opacity }, 0.001, "the hint is muted")
        // A size of one row: the second row is painted as outside it, the first up to the pointer as inside.
        mouse(robot, popup.square(column = 4, row = 0), MouseEvent.MOUSE_ENTERED)
        val fills =
            fx { listOf(popup.square(2, 1), popup.square(3, 1), popup.square(4, 0)).map { it.background.fills } }
        assertEquals(fills[0], fills[1])
        assertNotEquals(fills[1], fills[2])
    }
}
