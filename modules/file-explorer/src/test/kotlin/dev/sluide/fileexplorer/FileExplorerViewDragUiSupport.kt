package dev.sluide.fileexplorer

import javafx.event.Event
import javafx.event.EventType
import javafx.geometry.Point2D
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.control.TreeCell
import javafx.scene.control.TreeItem
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.PickResult
import javafx.scene.layout.HBox
import javafx.stage.Popup
import javafx.stage.Window
import org.testfx.api.FxRobot
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.test.fail
import kotlin.time.Duration.Companion.seconds

/**
 * What the drag UI tests share: synthetic mouse events at rows (a press, drags delivered to the pressed row as JavaFX
 * does, a release) and reading the rows. Needs a display, see `uiTest`.
 */
abstract class FileExplorerViewDragUiSupport : FileExplorerViewUiFixture() {
    protected fun open(
        robot: FxRobot,
        vararg expand: String,
    ) {
        robot.interact {
            view.open(project)
            expand.forEach { item(it).isExpanded = true }
        }
    }

    protected fun item(name: String): TreeItem<Path> =
        name.split('/').fold(view.projectNode) { folder, segment ->
            folder.children.first { it.value.fileName.toString() == segment }
        }

    /** The shown row of [name], laid out first: right after an expansion the rows may not be placed yet. */
    protected fun rowNamed(
        robot: FxRobot,
        name: String,
    ): TreeCell<*> {
        robot.interact {
            view.applyCss()
            view.layout()
        }
        return robot
            .lookup(".tree-cell")
            .queryAllAs(TreeCell::class.java)
            .first { it.isVisible && !it.isEmpty && it.text == name }
    }

    /** The middle of the row of [name], in the scene. */
    protected fun at(
        robot: FxRobot,
        name: String,
    ): Point2D = rowNamed(robot, name).let { it.localToScene(it.width / 2, it.height / 2) }

    protected fun selectedPaths(): List<Path> =
        view.selectionModel.selectedItems
            .filterNotNull()
            .sortedBy { view.getRow(it) }
            .map { it.value }

    protected fun select(
        robot: FxRobot,
        vararg names: String,
    ) = robot.interact {
        view.selectionModel.clearSelection()
        names.forEach { view.selectionModel.select(item(it)) }
    }

    /**
     * Fires a mouse event of [type] for [button] at [node] for the pointer at [point] in the scene, the primary button
     * [down] and the secondary one [secondaryDown] afterwards.
     */
    protected fun mouse(
        robot: FxRobot,
        node: Node,
        type: EventType<MouseEvent>,
        point: Point2D,
        down: Boolean,
        clickCount: Int = 1,
        button: MouseButton = MouseButton.PRIMARY,
        secondaryDown: Boolean = false,
        alt: Boolean = false,
    ) {
        robot.interact {
            val screen = view.scene.root.localToScreen(point)
            Event.fireEvent(
                node,
                MouseEvent(
                    node,
                    node,
                    type,
                    point.x,
                    point.y,
                    screen.x,
                    screen.y,
                    button,
                    clickCount,
                    false,
                    false,
                    alt,
                    false,
                    down,
                    false,
                    secondaryDown,
                    false,
                    button == MouseButton.SECONDARY && type == MouseEvent.MOUSE_PRESSED,
                    false,
                    PickResult(node, point.x, point.y),
                ),
            )
        }
    }

    /** A drag started on the row of [name]: pressed, then moved past the threshold. Returns the pressed row. */
    protected fun startDrag(
        robot: FxRobot,
        name: String,
    ): TreeCell<*> {
        val cell = rowNamed(robot, name)
        val start = cell.localToScene(cell.width / 2, cell.height / 2)
        mouse(robot, cell, MouseEvent.MOUSE_PRESSED, start, true)
        mouse(robot, cell, MouseEvent.MOUSE_DRAGGED, start.add(0.0, 10.0), true)
        return cell
    }

    protected fun dragTo(
        robot: FxRobot,
        pressed: Node,
        point: Point2D,
        alt: Boolean = false,
    ) = mouse(robot, pressed, MouseEvent.MOUSE_DRAGGED, point, true, alt = alt)

    protected fun release(
        robot: FxRobot,
        pressed: Node,
        point: Point2D,
        alt: Boolean = false,
    ) = mouse(robot, pressed, MouseEvent.MOUSE_RELEASED, point, false, alt = alt)

    /** Waits until [condition] holds; fails after 10 seconds, so a scenario that does not happen is not passed. */
    protected fun waitFor(
        message: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + 10.seconds.inWholeNanoseconds
        while (!condition()) {
            if (System.nanoTime() > deadline) fail(message)
            WaitForAsyncUtils.waitForFxEvents()
            Thread.sleep(50)
        }
    }

    /** The image beside the pointer while dragging; `null` if none shows. */
    protected fun dragImage(robot: FxRobot): HBox? {
        var image: HBox? = null
        robot.interact {
            image =
                Window
                    .getWindows()
                    .filterIsInstance<Popup>()
                    .filter { it.isShowing }
                    .flatMap { it.content }
                    .filterIsInstance<HBox>()
                    .singleOrNull { "explorer-drag-image" in it.styleClass }
        }
        return image
    }

    protected fun HBox.texts() = children.filterIsInstance<Label>().map { it.text }

    protected fun TreeCell<*>.isDropTarget() = pseudoClassStates.any { it.pseudoClassName == "drop-target" }
}
