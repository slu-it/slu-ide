package dev.sluide.editors.area

import javafx.beans.property.SimpleStringProperty
import javafx.event.EventHandler
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.MenuItem
import javafx.scene.control.TextField
import javafx.scene.control.Tooltip
import javafx.scene.input.ContextMenuEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.Region
import javafx.scene.shape.Rectangle
import javafx.stage.Stage
import javafx.stage.WindowEvent
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * UI tests of a tab header as a control: its layout, tooltip, mouse gestures and menu, also on the right side. Needs a
 * display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class TabHeaderInteractionUiTest : EditorAreaUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    private class NamedTab(
        name: String,
        override val focusOnShow: Boolean = false,
        private val iconSize: Double? = null,
    ) : EditorTab {
        override val title = SimpleStringProperty(name)
        override val tooltip = "About $name"
        override val content = TextField()

        override fun icon(): Node? = iconSize?.let { Rectangle(it, it) }
    }

    private fun openAll(
        robot: FxRobot,
        vararg tabs: EditorTab,
    ) = robot.interact {
        tabs.forEach(editor::open)
        layOut()
    }

    private fun layOut() {
        stage.scene.root.applyCss()
        stage.scene.root.layout()
    }

    private fun header(
        robot: FxRobot,
        name: String,
    ): Region = tabLabel(robot, name).parent as Region

    private fun isDragging(header: Node) = onFx { "dragging" in header.styleClass }

    private fun centre(node: Node) = onFx { node.localToScene(node.layoutBounds.centerX, node.layoutBounds.centerY) }

    @Test
    fun `headers keep the row's height and a longer title widens its header`(robot: FxRobot) {
        val plain = NamedTab("Plain")
        openAll(robot, plain, NamedTab("Tall", iconSize = 40.0))
        val header = header(robot, "Plain")
        assertEquals(header(robot, "Tall").height, header.height)

        val width = header.width
        robot.interact {
            plain.title.set("Plain with a much longer title")
            layOut()
        }

        assertTrue(header.width > width, "${header.width} <= $width")
    }

    @Test
    fun `a header has its tab's tooltip installed and a close button the keyboard does not stop at`(robot: FxRobot) {
        openAll(robot, NamedTab("Tool"))
        val header = header(robot, "Tool")

        val tooltip = editor.tabStrip.tooltipOf(editor.tabs.single())

        assertEquals("About Tool", tooltip.text)
        assertSame(tooltip, header.properties["javafx.scene.control.Tooltip"] as? Tooltip)
        assertFalse((header.lookup(".close-button") as Button).isFocusTraversable)
    }

    @Test
    fun `a header replaced on the other side stops following its file`(robot: FxRobot) {
        open(robot, textFile("a.txt"), textFile("b.txt"))
        val tab = editor.tabs.last()
        val old = editor.tabStrip.tooltipOf(tab)
        val text = old.text
        robot.interact { editor.editorTabs.moveTo(tab, Side.RIGHT) }
        assertNotSame(old, editor.stripOf(Side.RIGHT).tooltipOf(tab))

        move(robot, dir.resolve("b.txt"), dir.resolve("renamed.txt"))

        assertTrue(
            editor
                .stripOf(Side.RIGHT)
                .tooltipOf(tab)
                .text
                .endsWith("renamed.txt"),
        )
        assertEquals(text, old.text)
    }

    @Test
    fun `a dragged header stays under the pointer where it was grabbed`(robot: FxRobot) {
        openAll(robot, NamedTab("First"), NamedTab("Second"), NamedTab("Third"))
        val header = header(robot, "Second")
        val start = onFx { header.layoutX }

        dragBy(robot, header, 20.0, release = false)
        robot.interact { layOut() }

        assertEquals(start + 20.0, onFx { header.layoutX }, 1.0)
    }

    @Test
    fun `a drag starts only beyond 5 px, in x and in y`(robot: FxRobot) {
        openAll(robot, NamedTab("First"), NamedTab("Second"))
        val header = header(robot, "First")

        for ((dx, dy) in listOf(5.0 to 0.0, 0.0 to 5.0)) {
            robot.interact {
                fireMouse(header, MouseEvent.MOUSE_PRESSED, sceneX = 30.0, sceneY = 10.0)
                fireMouse(header, MouseEvent.MOUSE_DRAGGED, sceneX = 30.0 + dx, sceneY = 10.0 + dy)
            }
            assertFalse(isDragging(header), "after $dx, $dy")
            releaseOn(robot, header, 30.0, 10.0)
        }
    }

    @Test
    fun `only the primary button's release ends a drag, and no drag starts after it`(robot: FxRobot) {
        openAll(robot, NamedTab("First"), NamedTab("Second"))
        val header = header(robot, "First")
        val at = centre(header)

        dragTo(robot, header, at.x + 20.0, at.y, release = false)
        robot.interact {
            fireMouse(header, MouseEvent.MOUSE_RELEASED, MouseButton.SECONDARY, at.x + 20.0, at.y)
        }
        assertTrue(isDragging(header))

        releaseOn(robot, header, at.x + 20.0, at.y)
        robot.interact { fireMouse(header, MouseEvent.MOUSE_DRAGGED, sceneX = at.x + 60.0, sceneY = at.y) }

        assertFalse(isDragging(header))
    }

    @Test
    fun `a press of another button than the primary one neither selects the tab nor starts a drag`(robot: FxRobot) {
        val second = NamedTab("Second")
        openAll(robot, NamedTab("First"), second)
        val header = header(robot, "First")
        val at = centre(header)

        robot.interact {
            fireMouse(header, MouseEvent.MOUSE_PRESSED, MouseButton.SECONDARY, at.x, at.y)
        }
        assertSame(second, editor.selectedTab)

        robot.interact {
            fireMouse(header, MouseEvent.MOUSE_DRAGGED, MouseButton.SECONDARY, at.x + 40.0, at.y)
        }
        assertFalse(isDragging(header))
    }

    @Test
    fun `a tab closed after its header was pressed is not dragged`(robot: FxRobot) {
        val first = NamedTab("First")
        openAll(robot, first, NamedTab("Second"))
        val header = header(robot, "First")
        val at = centre(header)

        robot.interact {
            fireMouse(header, MouseEvent.MOUSE_PRESSED, sceneX = at.x, sceneY = at.y)
            editor.close(first)
            fireMouse(header, MouseEvent.MOUSE_DRAGGED, sceneX = at.x + 40.0, sceneY = at.y)
        }

        assertFalse(isDragging(header))
    }

    @Test
    fun `the context menu opens at the pointer and the request goes no further`(robot: FxRobot) {
        openAll(robot, NamedTab("Tool"))
        val header = header(robot, "Tool")
        var passedOn = 0
        robot.interact { editor.onContextMenuRequested = EventHandler<ContextMenuEvent> { passedOn++ } }
        val bounds = onFx { header.localToScreen(header.boundsInLocal) }

        robot.interact { requestContextMenu(header) }

        val menu = editor.tabStrip.contextMenuOf(editor.tabs.single())
        assertEquals(bounds.minX + 1, onFx { menu.anchorX }, 20.0)
        assertEquals(bounds.minY + 1, onFx { menu.anchorY }, 20.0)
        assertEquals(0, passedOn)
        robot.interact { menu.hide() }
    }

    /** The entries of the menu of [tab] on [side] as showing it sets them, without opening a popup. */
    private fun shownMenu(
        robot: FxRobot,
        tab: EditorTab,
        side: Side,
    ): List<MenuItem> {
        val menu = editor.stripOf(side).contextMenuOf(tab)
        robot.interact { menu.onShowing.handle(WindowEvent(menu, WindowEvent.WINDOW_SHOWING)) }
        return onFx { menu.items.toList() }
    }

    @Test
    fun `the menu offers the move once, however often it is shown, also to the only tab left of a split`(
        robot: FxRobot,
    ) {
        val left = NamedTab("Left")
        val right = NamedTab("Right")
        openAll(robot, left)
        robot.interact { editor.openOnSide(right, right = true) }

        shownMenu(robot, left, Side.LEFT)
        val move = shownMenu(robot, left, Side.LEFT).filter { it.text == "Move to Right Side" }

        assertEquals(1, move.size)
        assertFalse(move.single().isDisable)
    }

    @Test
    fun `a tab on the right side asks before it closes and takes the focus when its header is clicked`(
        robot: FxRobot,
    ) {
        openAll(robot, NamedTab("Left"))
        val warning = WarningTab("Busy", "Busy is still running.")
        val field = NamedTab("Field", focusOnShow = true)
        var answer = false
        val asked = mutableListOf<List<String>>()
        robot.interact {
            editor.confirmClose = {
                asked += it
                answer
            }
            editor.openOnSide(warning, right = true)
            editor.openOnSide(field, right = true)
            layOut()
        }

        robot.interact { click(header(robot, "Busy"), MouseButton.MIDDLE) }
        assertEquals(listOf(listOf("Busy is still running.")), asked)
        assertTrue(warning in editor.tabs)
        answer = true
        robot.interact { click(header(robot, "Busy"), MouseButton.MIDDLE) }
        assertFalse(warning in editor.tabs)

        robot.interact { click(header(robot, "Field").lookup(".label") as Label) }

        assertSame(field.content, focusOwner())
    }
}
