package dev.sluide.testruns.editor

import javafx.application.ColorScheme
import javafx.event.Event
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.scene.control.Tooltip
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.input.PickResult
import javafx.scene.layout.HBox
import javafx.scene.paint.Color
import javafx.scene.shape.Polygon
import javafx.stage.Stage
import javafx.util.Duration
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

// UI tests: a ▶ has a Tooltip, which only the FX toolkit makes, and its size and colour are computed by CSS in a scene.
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class RunGutterUiTest {
    private val marks = RunMarks<String>()
    private val editor = FakeGutterEditor()
    private val runs = mutableListOf<Pair<Path, String>>()
    private val row = HBox()
    private lateinit var stage: Stage

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        stage.scene = Scene(row, 100.0, 40.0)
        stage.show()
    }

    /** The ▶ of a marked line, in the scene under the gutter's stylesheet. */
    private fun shownMark(robot: FxRobot): Node {
        lateinit var mark: Node
        robot.interact {
            RunGutter(editor, marks, { "Run $it" }) { file, name -> runs += file to name }
            marks.marks = mapOf(3 to "it_works")
            stage.scene.stylesheets.setAll(editor.stylesheets)
            mark = checkNotNull(editor.gutterColumns.singleOrNull()?.invoke(3)) { "no ▶ on the marked line" }
            row.children.setAll(mark)
            row.applyCss()
            row.layout()
        }
        return mark
    }

    @Test
    fun `a mark is a green triangle of 7 by 9 px in a 14 px box, lighter in the dark theme`(robot: FxRobot) {
        robot.interact { stage.scene.preferences.colorScheme = ColorScheme.LIGHT }
        val mark = shownMark(robot)
        val triangle = onFx { (mark as Parent).childrenUnmodifiable.single() as Polygon }

        assertEquals(listOf(RUN_MARK_STYLE_CLASS), onFx { mark.styleClass.toList() })
        assertEquals(listOf(14.0, 14.0), onFx { listOf(mark.layoutBounds.width, mark.layoutBounds.height) })
        assertEquals(listOf(7.0, 9.0), onFx { listOf(triangle.layoutBounds.width, triangle.layoutBounds.height) })
        assertEquals(Color.web("#2e8b57"), onFx { triangle.fill })

        robot.interact {
            stage.scene.preferences.colorScheme = ColorScheme.DARK
            row.applyCss()
        }
        assertEquals(Color.web("#5cc08a"), onFx { triangle.fill })
    }

    @Test
    fun `a primary click runs the mark with the editor's file at the click, a secondary click nothing`(robot: FxRobot) {
        val mark = shownMark(robot)
        val moved = Path.of("/project/moved.txt")
        robot.interact { editor.fileProperty.set(moved) }

        click(robot, mark, MouseButton.SECONDARY)
        click(robot, mark, MouseButton.MIDDLE)
        assertEquals(emptyList(), runs, "only the primary button runs")
        click(robot, mark, MouseButton.PRIMARY)

        assertEquals(listOf(moved to "it_works"), runs)
    }

    @Test
    fun `a mark shows its label as a tooltip after 300 ms, under a hand cursor`(robot: FxRobot) {
        val mark = shownMark(robot)

        val tooltip = onFx { mark.properties["javafx.scene.control.Tooltip"] as Tooltip }

        assertEquals("Run it_works", onFx { tooltip.text })
        assertEquals(Duration.millis(300.0), onFx { tooltip.showDelay })
        assertEquals(Cursor.HAND, onFx { mark.cursor })
    }

    /** Reads the scene on the FX thread. */
    private fun <T> onFx(read: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { read() }).get(5, TimeUnit.SECONDS)

    /** Fires the click of [button] at [node]. */
    private fun click(
        robot: FxRobot,
        node: Node,
        button: MouseButton,
    ) {
        robot.interact {
            Event.fireEvent(
                node,
                MouseEvent(
                    MouseEvent.MOUSE_CLICKED,
                    1.0,
                    1.0,
                    1.0,
                    1.0,
                    button,
                    1,
                    false,
                    false,
                    false,
                    false,
                    button == MouseButton.PRIMARY,
                    button == MouseButton.MIDDLE,
                    button == MouseButton.SECONDARY,
                    false,
                    false,
                    true,
                    PickResult(node, 1.0, 1.0),
                ),
            )
        }
    }
}
