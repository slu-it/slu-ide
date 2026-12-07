package dev.sluide.fileexplorer

import dev.sluide.fileexplorer.actions.CopyQuestion
import dev.sluide.fileexplorer.actions.MoveQuestion
import javafx.event.Event
import javafx.geometry.Point2D
import javafx.scene.control.TextField
import javafx.scene.control.skin.VirtualFlow
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseEvent
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.util.Duration
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The hand-off of an entry drag to [FileExplorerView.dragOutside] while the pointer is outside the tree (ADR 0206),
 * with synthetic mouse events as in [FileExplorerViewDragUiTest]. Needs a scene: pointer events at rows and the drag
 * image window. Needs a display, see `uiTest`.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class FileExplorerViewDragOutsideUiTest : FileExplorerViewDragUiSupport() {
    private lateinit var other: TextField
    private val questions = mutableListOf<MoveQuestion>()
    private val copyQuestions = mutableListOf<CopyQuestion>()
    private val opened = mutableListOf<Path>()

    @Start
    fun start(stage: Stage) {
        other = TextField()
        startView(stage, configure = {
            it.dragExpandDelay = Duration.minutes(60.0)
            it.confirmMove = { question ->
                questions += question
                true
            }
            it.dragCopyModifier = { alt, _ -> alt }
            it.confirmCopy = { question ->
                copyQuestions += question
                true
            }
            it.onOpenFile = { path -> opened.add(path) }
        }, wrap = { VBox(other, it) })
    }

    /** Records what the drag hands to [FileExplorerView.dragOutside]. */
    private class RecordingOutside : ExplorerDragOutside {
        val calls = mutableListOf<String>()

        override fun over(
            files: List<Path>,
            screenX: Double,
            screenY: Double,
        ): Boolean {
            calls += "over $files ${screenX.toInt()},${screenY.toInt()}"
            return true
        }

        override fun exit() {
            calls += "exit"
        }

        override fun drop(
            files: List<Path>,
            screenX: Double,
            screenY: Double,
        ): Boolean {
            calls += "drop $files ${screenX.toInt()},${screenY.toInt()}"
            return true
        }
    }

    /** The middle of the text field above the tree, in the scene: outside the tree. */
    private fun outsidePoint(robot: FxRobot): Point2D {
        var point = Point2D.ZERO
        robot.interact { point = other.localToScene(other.width / 2, other.height / 2) }
        return point
    }

    private fun screenOf(
        robot: FxRobot,
        point: Point2D,
    ): String {
        var screen = Point2D.ZERO
        robot.interact { screen = view.scene.root.localToScreen(point) }
        return "${screen.x.toInt()},${screen.y.toInt()}"
    }

    @Test
    fun `a drag leaving the tree hands the dragged paths and the screen point to the outside, with no folder target`(
        robot: FxRobot,
    ) {
        project.resolve("a.txt").createFile()
        project.resolve("target").createDirectories()
        open(robot)
        val outside = RecordingOutside()
        view.dragOutside = outside

        val pressed = startDrag(robot, "a.txt")
        // Inside the tree first: nothing goes outside.
        dragTo(robot, pressed, at(robot, "target"))
        assertEquals(emptyList(), outside.calls)
        val away = outsidePoint(robot)
        dragTo(robot, pressed, away)

        assertEquals(listOf("over ${listOf(project.resolve("a.txt"))} ${screenOf(robot, away)}"), outside.calls)
        assertNull(view.dropTarget())
        assertFalse(rowNamed(robot, "target").isDropTarget())
        assertNotNull(dragImage(robot))
    }

    @Test
    fun `moving back into the tree calls exit once and the folder target is back`(robot: FxRobot) {
        project.resolve("a.txt").createFile()
        project.resolve("target").createDirectories()
        open(robot)
        val outside = RecordingOutside()
        view.dragOutside = outside

        val pressed = startDrag(robot, "a.txt")
        dragTo(robot, pressed, outsidePoint(robot))
        dragTo(robot, pressed, at(robot, "target"))
        dragTo(robot, pressed, at(robot, "target"))

        assertEquals(listOf("over", "exit"), outside.calls.map { it.substringBefore(' ') })
        assertTrue(rowNamed(robot, "target").isDropTarget())
    }

    @Test
    fun `a release outside drops there and moves, copies and opens nothing, selecting the entry again`(robot: FxRobot) {
        project.resolve("a.txt").createFile()
        project.resolve("target").createDirectories()
        open(robot)
        val outside = RecordingOutside()
        view.dragOutside = outside

        val pressed = startDrag(robot, "a.txt")
        val away = outsidePoint(robot)
        dragTo(robot, pressed, away)
        release(robot, pressed, away)
        mouse(robot, pressed, MouseEvent.MOUSE_CLICKED, away, false, clickCount = 2)
        WaitForAsyncUtils.waitForFxEvents()

        val files = listOf(project.resolve("a.txt"))
        assertEquals(
            listOf("over $files ${screenOf(robot, away)}", "drop $files ${screenOf(robot, away)}"),
            outside.calls,
        )
        assertEquals(emptyList(), questions)
        assertEquals(emptyList(), copyQuestions)
        assertEquals(emptyList(), opened)
        assertTrue(project.resolve("a.txt").exists())
        assertEquals(files, selectedPaths())
        assertNull(dragImage(robot))
    }

    @Test
    fun `Escape outside calls exit once`(robot: FxRobot) {
        project.resolve("a.txt").createFile()
        open(robot)
        val outside = RecordingOutside()
        view.dragOutside = outside

        val pressed = startDrag(robot, "a.txt")
        dragTo(robot, pressed, outsidePoint(robot))
        robot.interact {
            Event.fireEvent(view, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false))
        }
        release(robot, pressed, outsidePoint(robot))

        assertEquals(listOf("over", "exit"), outside.calls.map { it.substringBefore(' ') })
    }

    @Test
    fun `a drag beginning inside the tree and ending there never calls the outside`(robot: FxRobot) {
        project.resolve("a.txt").createFile()
        project.resolve("target").createDirectories()
        open(robot)
        val outside = RecordingOutside()
        view.dragOutside = outside

        val pressed = startDrag(robot, "a.txt")
        dragTo(robot, pressed, at(robot, "target"))
        release(robot, pressed, at(robot, "target"))
        waitFor("the move happens") { project.resolve("target/a.txt").exists() }

        assertEquals(emptyList(), outside.calls)
    }

    @Test
    fun `a release inside the tree after moving outside calls exit and moves into the folder`(robot: FxRobot) {
        project.resolve("a.txt").createFile()
        project.resolve("target").createDirectories()
        open(robot)
        val outside = RecordingOutside()
        view.dragOutside = outside

        val pressed = startDrag(robot, "a.txt")
        dragTo(robot, pressed, outsidePoint(robot))
        release(robot, pressed, at(robot, "target"))
        waitFor("the move happens") { project.resolve("target/a.txt").exists() }

        assertEquals(listOf("over", "exit"), outside.calls.map { it.substringBefore(' ') })
    }

    @Test
    fun `the copy badge is hidden outside the tree, also when the modifier is pressed there, and back inside`(
        robot: FxRobot,
    ) {
        project.resolve("a.txt").createFile()
        project.resolve("target").createDirectories()
        open(robot)
        view.dragOutside = RecordingOutside()

        val pressed = startDrag(robot, "a.txt")
        dragTo(robot, pressed, outsidePoint(robot), alt = true)
        assertFalse(checkNotNull(dragImage(robot)).texts().contains("+"), "no badge outside")
        robot.interact {
            Event.fireEvent(view, KeyEvent(KeyEvent.KEY_RELEASED, "", "", KeyCode.ALT, false, false, false, false))
            Event.fireEvent(view, KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ALT, false, false, true, false))
        }
        assertFalse(checkNotNull(dragImage(robot)).texts().contains("+"), "no badge when pressed outside")
        dragTo(robot, pressed, at(robot, "target"), alt = true)
        assertTrue(checkNotNull(dragImage(robot)).texts().contains("+"), "the badge is back inside")
        release(robot, pressed, at(robot, "target"), alt = true)
        waitFor("the copy question is asked") { copyQuestions.isNotEmpty() }
    }

    @Test
    fun `the tree does not scroll while the pointer is outside`(robot: FxRobot) {
        (1..60).forEach { project.resolve("d%02d".format(it)).createDirectories() }
        open(robot)
        view.dragOutside = RecordingOutside()

        fun firstVisible(): Int {
            var index = -1
            robot.interact { index = (view.lookup(".virtual-flow") as VirtualFlow<*>).firstVisibleCell?.index ?: -1 }
            return index
        }
        val pressed = startDrag(robot, "d01")
        var bottom = Point2D.ZERO
        robot.interact { bottom = view.localToScene(view.width / 2, view.height - 4) }
        dragTo(robot, pressed, bottom)
        waitFor("the tree scrolls") { firstVisible() > 0 }
        // The rows keep scrolling (and being reused) while the test works, so a row picked here may be gone from the
        // tree when the event is fired; the tree's own virtual flow stays, and the tree's filters see events fired at
        // it too.
        val flow = view.lookup(".virtual-flow")
        dragTo(robot, flow, outsidePoint(robot))
        val before = firstVisible()
        // No signal for a scroll that must not happen: several scroll intervals (40 ms) pass.
        Thread.sleep(400)

        assertEquals(before, firstVisible())
        release(robot, flow, outsidePoint(robot))
    }
}
