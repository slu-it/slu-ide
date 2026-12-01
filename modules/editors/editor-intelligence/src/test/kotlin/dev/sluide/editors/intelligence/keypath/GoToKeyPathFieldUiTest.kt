package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.EditorUiFixture
import dev.sluide.editors.intelligence.awaitTrue
import dev.sluide.editors.intelligence.ui.CaretOverlays
import dev.sluide.editors.intelligence.ui.SearchAnchor
import javafx.event.Event
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.stage.Popup
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Go to field by itself in a window with a real code view: what it shows and how it takes the focus, hands it back
 * to the node its anchor names, clears its problem when the query is edited, takes Enter and Escape and keeps every
 * other key from the editor beneath, and what hides it. How the flow answers is `KeyPathGoToTest`'s. Needs a display:
 * focus, popup windows and the key routing through them exist only on screen.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class GoToKeyPathFieldUiTest : EditorUiFixture() {
    @TempDir
    lateinit var dir: Path

    /** A control of the window the field gives the focus back to, as its anchor names it. */
    private lateinit var returnTo: TextField
    private lateinit var editor: ExtensibleCodeEditor
    private lateinit var field: GoToKeyPathField

    @Start
    fun start(stage: Stage) = startStage(stage)

    @AfterEach
    fun close() {
        fx { if (this::field.isInitialized) field.close() }
        closeView()
    }

    private fun setUp(robot: FxRobot) {
        editor = open(robot, dir.resolve("a.json"), "{}", emptyList())
        returnTo = fx { TextField() }
        robot.interact { container.children += returnTo }
        field =
            fx {
                GoToKeyPathField(editor) {
                    val bounds = area().localToScreen(area().boundsInLocal)
                    SearchAnchor(stage, bounds, returnTo)
                }
            }
    }

    private val submitted = mutableListOf<String>()

    private fun show(robot: FxRobot): Boolean {
        var shown = false
        robot.interact { shown = field.show("Go to JSON Path", { submitted += it }, false) }
        return shown
    }

    private fun popup(): Popup {
        awaitTrue("the field") { popups("go-to-key-path-popup").isNotEmpty() }
        return popups("go-to-key-path-popup").first()
    }

    /**
     * Presses [code] on the field; whether the press went on to the field's own handlers, which a key the field's
     * filter consumed does not (a fired event is copied on its way, so its own flag says nothing).
     */
    private fun key(
        robot: FxRobot,
        code: KeyCode,
    ): Boolean {
        var reached = false
        val handler = javafx.event.EventHandler<KeyEvent> { reached = true }
        robot.interact {
            field.field.addEventHandler(KeyEvent.KEY_PRESSED, handler)
            Event.fireEvent(field.field, KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false))
            field.field.removeEventHandler(KeyEvent.KEY_PRESSED, handler)
        }
        return reached
    }

    @Test
    fun `showing puts the title and an empty field in a popup that has the focus, hidden and shown again, emptied`(
        robot: FxRobot,
    ) {
        setUp(robot)

        assertTrue(show(robot))
        val popup = popup()
        assertTrue(fx { field.isShowing })
        assertEquals("Go to JSON Path", fx { (popup.content.single().lookup(".go-to-key-path-title") as Label).text })
        assertTrue(fx { field.field.scene.focusOwner === field.field })
        robot.interact { field.field.text = "typed" }

        assertTrue(show(robot))
        assertEquals("", fx { field.field.text }, "a field shown again starts empty")
        assertEquals(1, popups("go-to-key-path-popup").size)
    }

    @Test
    fun `a field with no place to show in does not show`(robot: FxRobot) {
        setUp(robot)
        fx { field.close() }
        field = fx { GoToKeyPathField(editor) { null } }

        assertFalse(show(robot))
        assertFalse(fx { field.isShowing })
    }

    @Test
    fun `a problem shows under the field and goes when the query is edited or the problem cleared`(robot: FxRobot) {
        setUp(robot)
        show(robot)
        assertFalse(fx { field.problem.isVisible || field.problem.isManaged }, "no problem at first")

        robot.interact { field.showProblem("Not found: x") }
        assertEquals("Not found: x", fx { field.problem.text })
        assertTrue(fx { field.problem.isVisible && field.problem.isManaged })

        robot.interact { field.field.text = "y" }
        assertEquals("", fx { field.problem.text })
        assertFalse(fx { field.problem.isVisible || field.problem.isManaged })

        robot.interact { field.showProblem("again") }
        robot.interact { field.showProblem(null) }
        assertFalse(fx { field.problem.isVisible })
        assertFalse(fx { field.problem.isManaged })
    }

    @Test
    fun `Enter tells the query typed and Escape closes, both consumed, the focus going to the anchor's node`(
        robot: FxRobot,
    ) {
        setUp(robot)
        show(robot)
        robot.interact { field.field.text = "a.b" }

        assertFalse(key(robot, KeyCode.ENTER), "taken by the field")
        assertEquals(listOf("a.b"), submitted)
        assertTrue(fx { field.isShowing }, "Enter leaves the closing to the flow")

        assertFalse(key(robot, KeyCode.ESCAPE), "taken by the field")
        awaitTrue("the field closed") { popups("go-to-key-path-popup").isEmpty() }
        awaitTrue("the focus is where the anchor said") { fx { returnTo.isFocused } }
        key(robot, KeyCode.ENTER)
        assertEquals(listOf("a.b"), submitted, "nothing is told after closing")
    }

    @Test
    fun `a key the field does not take stops at the popup's content and goes no further`(robot: FxRobot) {
        setUp(robot)
        show(robot)
        val popup = popup()
        val seen = mutableListOf<KeyCode>()
        robot.interact { popup.scene.addEventHandler(KeyEvent.KEY_PRESSED) { seen += it.code } }

        robot.interact {
            Event.fireEvent(
                field.field,
                // Shift+F6 is a key the text field leaves alone (it takes the typed keys itself).
                KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F6, true, false, false, false),
            )
        }

        assertEquals(emptyList(), seen)
    }

    @Test
    fun `a problem makes the popup taller and clearing it shrinks it again`(robot: FxRobot) {
        setUp(robot)
        show(robot)
        val popup = popup()
        val plain = fx { popup.height }

        robot.interact { field.showProblem("Not found: x") }
        val withProblem = fx { popup.height }
        assertTrue(withProblem > plain, "$withProblem is not taller than $plain")

        robot.interact { field.showProblem(null) }
        assertEquals(plain, fx { popup.height })
    }

    @Test
    fun `an anchor whose window was never shown gives no popup`(robot: FxRobot) {
        setUp(robot)
        fx { field.close() }
        val hidden = fx { Stage() }
        field =
            fx {
                GoToKeyPathField(editor) {
                    SearchAnchor(hidden, area().localToScreen(area().boundsInLocal), returnTo)
                }
            }

        assertFalse(show(robot))
        assertEquals(emptyList(), popups("go-to-key-path-popup"))
    }

    @Test
    fun `moving the window or the focus leaving the field closes it`(robot: FxRobot) {
        setUp(robot)
        show(robot)
        popup()
        robot.interact { stage.x += 10 }
        awaitTrue("closed by the window's x") { popups("go-to-key-path-popup").isEmpty() }

        show(robot)
        popup()
        robot.interact { stage.y += 10 }
        awaitTrue("closed by the window's y") { popups("go-to-key-path-popup").isEmpty() }

        show(robot)
        popup()
        robot.interact { fx { field.field.parent }.requestFocus() }
        awaitTrue("closed by the field losing the focus") { popups("go-to-key-path-popup").isEmpty() }
    }

    @Test
    fun `closing hides the field and takes its overlay away`(robot: FxRobot) {
        val before = fx { CaretOverlays.editorCount }
        setUp(robot)
        show(robot)
        popup()
        assertTrue(fx { CaretOverlays.editorCount } > before, "an overlay of the editor")

        robot.interact { field.close() }

        assertFalse(fx { field.isShowing })
        assertEquals(before, fx { CaretOverlays.editorCount })
    }
}
