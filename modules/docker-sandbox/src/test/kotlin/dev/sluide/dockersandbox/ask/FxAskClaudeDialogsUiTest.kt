package dev.sluide.dockersandbox.ask

import dev.sluide.dockersandbox.SessionChoice
import javafx.application.Platform
import javafx.event.Event
import javafx.geometry.Orientation
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.scene.control.DialogPane
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.ScrollBar
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The chooser dialog needs a scene (focus, cells, default button), so this is a UI test; it shows the dialog with
 * `show()`, as `showAndWait` would block the test. Needs a display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class FxAskClaudeDialogsUiTest {
    private lateinit var stage: Stage
    private val shown = mutableListOf<SessionChooser>()

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        stage.scene = Scene(StackPane(Label()), 300.0, 200.0)
        stage.show()
    }

    @AfterEach
    fun closeDialogs() {
        // A dialog left showing would block the next test's window.
        WaitForAsyncUtils.asyncFx { shown.forEach { it.dialog.close() } }.get()
    }

    /** Runs [read] on the FX thread, where the controls may be read. */
    private fun <T> onFx(read: () -> T): T = WaitForAsyncUtils.asyncFx<T> { read() }.get()

    private fun show(
        robot: FxRobot,
        newSessionProblem: String? = null,
        preselected: Int = 1,
        sessions: List<String> = listOf("Docker Sandbox 1", "Docker Sandbox 2"),
        style: String = "",
    ): SessionChooser {
        var chooser: SessionChooser? = null
        robot.interact {
            chooser =
                SessionChooser(
                    sessions,
                    "New Session (Claude Code)",
                    newSessionProblem,
                    preselected,
                    stage,
                ).also(shown::add)
            // The font decides the height of a row; the real application's is not the test's default.
            chooser.list.style = style
            chooser.dialog.show()
        }
        // The dialog sizes its list in a later FX event after it is shown, the window lays out and the list scrolls in
        // the pulses after that: wait until the window fits its content and the preselected row is in view.
        val shownChooser = checkNotNull(chooser)
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            onFx {
                val pane = shownChooser.dialog.dialogPane
                pane.height == pane.prefHeight(-1.0) &&
                    rowsInsideViewport(shownChooser, preselected.coerceIn(0, sessions.size))
            }
        }
        return checkNotNull(chooser)
    }

    private fun verticalScrollBar(chooser: SessionChooser): ScrollBar =
        chooser.list
            .lookupAll(".scroll-bar")
            .filterIsInstance<ScrollBar>()
            .single { it.orientation == Orientation.VERTICAL }

    /** Whether the cells of [indexes] are laid out and entirely inside the list (its viewport, borders aside). */
    private fun rowsInsideViewport(
        chooser: SessionChooser,
        vararg indexes: Int,
    ): Boolean {
        val viewport = chooser.list.localToScene(chooser.list.layoutBounds)
        return indexes.all { index ->
            val cell =
                chooser.list
                    .lookupAll(".list-cell")
                    .filterIsInstance<ListCell<String>>()
                    .firstOrNull { it.index == index && it.isVisible && !it.isEmpty }
            cell != null &&
                cell.localToScene(cell.layoutBounds).let { it.minY >= viewport.minY && it.maxY <= viewport.maxY }
        }
    }

    private fun SessionChooser.cell(index: Int): ListCell<String> =
        list.lookupAll(".list-cell").filterIsInstance<ListCell<String>>().single { it.index == index }

    private fun SessionChooser.askType() = dialog.dialogPane.buttonTypes.first()

    private fun SessionChooser.button(type: ButtonType) = dialog.dialogPane.lookupButton(type) as Button

    /** A click on [cell] as a pointer makes it: press, release, clicked with the click [count]. */
    private fun click(
        cell: ListCell<String>,
        count: Int,
        button: MouseButton = MouseButton.PRIMARY,
    ) {
        for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            Event.fireEvent(
                cell,
                MouseEvent(
                    type,
                    5.0,
                    5.0,
                    5.0,
                    5.0,
                    button,
                    count,
                    false,
                    false,
                    false,
                    false,
                    type != MouseEvent.MOUSE_RELEASED,
                    false,
                    false,
                    true,
                    false,
                    true,
                    null,
                ),
            )
        }
    }

    /** Presses [code] on the list as the keyboard would; returns the event, to see whether the list consumed it. */
    private fun press(
        chooser: SessionChooser,
        code: KeyCode,
    ): KeyEvent {
        val event = KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)
        Event.fireEvent(chooser.list, event)
        return event
    }

    private fun pressEnter(chooser: SessionChooser) = press(chooser, KeyCode.ENTER)

    @Test
    fun `lists the sessions then the new session, titled Ask Claude, the preselected row selected and focused`(
        robot: FxRobot,
    ) {
        val chooser = show(robot)

        assertSame(stage, onFx { chooser.dialog.owner })
        assertEquals("Ask Claude", onFx { chooser.dialog.title })
        assertEquals("Which session should explain this?", onFx { chooser.dialog.headerText })
        assertEquals(
            listOf("Docker Sandbox 1", "Docker Sandbox 2", "New Session (Claude Code)"),
            onFx { chooser.list.items.toList() },
        )
        assertEquals(1, onFx { chooser.list.selectionModel.selectedIndex })
        assertTrue(onFx { chooser.list.isFocused }, "the list has the focus")
        val ask = onFx { chooser.askType() }
        assertEquals("Ask", ask.text)
        assertEquals(ButtonBar.ButtonData.OK_DONE, ask.buttonData)
        assertTrue(onFx { chooser.button(ask).isDefaultButton })
    }

    @Test
    fun `Ask answers the selected session`(robot: FxRobot) {
        val chooser = show(robot, preselected = 0)

        robot.interact { chooser.button(chooser.askType()).fire() }

        assertEquals(SessionChoice.Existing(0), onFx { chooser.dialog.result })
        assertFalse(onFx { chooser.dialog.isShowing })
    }

    @Test
    fun `a new session with a problem shows it, is not choosable and leaves Ask disabled`(robot: FxRobot) {
        val chooser = show(robot, newSessionProblem = "No folder is open.")
        val ask = onFx { chooser.button(chooser.askType()) }

        assertEquals("New Session (Claude Code) — No folder is open.", onFx { chooser.list.items.last() })
        assertTrue(onFx { chooser.cell(2).isDisable }, "the row is greyed out and takes no click")
        assertFalse(onFx { chooser.cell(1).isDisable })
        assertFalse(onFx { ask.isDisable })

        robot.interact { chooser.list.selectionModel.select(2) }
        assertTrue(onFx { ask.isDisable })
        robot.interact { pressEnter(chooser) }
        assertTrue(onFx { chooser.dialog.isShowing }, "Enter on it does not ask")
        assertNull(onFx { chooser.dialog.result })
    }

    @Test
    fun `a new session without a problem can be chosen`(robot: FxRobot) {
        val chooser = show(robot, preselected = 2)

        assertFalse(onFx { chooser.button(chooser.askType()).isDisable })
        robot.interact { chooser.button(chooser.askType()).fire() }

        assertSame(SessionChoice.NewSession, onFx { chooser.dialog.result })
    }

    @Test
    fun `a single click or a secondary double-click does not ask, a primary double-click does`(robot: FxRobot) {
        val chooser = show(robot, preselected = 1)

        // The press of a synthetic click selects nothing, so the row is selected by the model.
        robot.interact { chooser.list.selectionModel.select(0) }
        robot.interact { click(chooser.cell(0), 2, MouseButton.SECONDARY) }
        assertTrue(onFx { chooser.dialog.isShowing }, "a secondary double-click does not ask")
        assertNull(onFx { chooser.dialog.result })
        robot.interact { click(chooser.cell(0), 1) }
        assertTrue(onFx { chooser.dialog.isShowing })
        assertNull(onFx { chooser.dialog.result })

        robot.interact { click(chooser.cell(0), 2) }

        assertEquals(SessionChoice.Existing(0), onFx { chooser.dialog.result })
        assertFalse(onFx { chooser.dialog.isShowing })
    }

    @Test
    fun `Enter on a session asks`(robot: FxRobot) {
        val chooser = show(robot)

        robot.interact { pressEnter(chooser) }

        assertEquals(SessionChoice.Existing(1), onFx { chooser.dialog.result })
        assertFalse(onFx { chooser.dialog.isShowing })
    }

    @Test
    fun `rows show their titles, and the list and dialog are sized to their rows`(robot: FxRobot) {
        val chooser = show(robot)

        assertEquals("Docker Sandbox 1", onFx { chooser.cell(0).text })
        assertEquals("New Session (Claude Code)", onFx { chooser.cell(2).text })
        assertFalse(onFx { chooser.cell(2).isDisable }, "a new session without a problem is not greyed out")
        onFx {
            assertEquals(420.0, chooser.list.prefWidth)
            assertEquals(Region.USE_PREF_SIZE, chooser.list.minHeight)
            assertEquals(Region.USE_PREF_SIZE, chooser.dialog.dialogPane.minHeight)
        }
    }

    @Test
    fun `many sessions give the list ten rows and scroll to the preselected one`(robot: FxRobot) {
        val sessions = (1..12).map { "Docker Sandbox $it" }
        val chooser = show(robot, preselected = 11, sessions = sessions)

        assertTrue(onFx { verticalScrollBar(chooser).isVisible }, "more than ten rows scroll")
        assertTrue(onFx { rowsInsideViewport(chooser, 11) }, "the preselected row is scrolled into view")
        // Scrolled to the end, about ten rows show (three would be the minimum): the last nine fully, not the first two.
        assertTrue(onFx { rowsInsideViewport(chooser, 3, 4, 5, 6, 7, 8, 9, 10, 11) }, "the last nine rows show")
        assertFalse(onFx { rowsInsideViewport(chooser, 1) }, "not all twelve")
        assertEquals("Docker Sandbox 12", onFx { chooser.cell(11).text })
    }

    @Test
    fun `three entries show every row fully, without a scrollbar, whatever the font`(robot: FxRobot) {
        for (style in listOf("", "-fx-font-size: 20px;")) {
            val chooser = show(robot, style = style)

            assertTrue(
                onFx { rowsInsideViewport(chooser, 0, 1, 2) },
                "all three rows are fully inside the list: $style",
            )
            assertFalse(onFx { verticalScrollBar(chooser).isVisible }, "no scrollbar: $style")
            robot.interact { chooser.dialog.close() }
        }
    }

    @Test
    fun `the dialog is centred over its owner after it was sized to its rows`(robot: FxRobot) {
        val chooser = show(robot, preselected = 11, sessions = (1..12).map { "Docker Sandbox $it" })

        onFx {
            val dialog = chooser.dialog
            assertEquals(stage.x + stage.width / 2, dialog.x + dialog.width / 2, 1.0)
            assertEquals(stage.y + stage.height / 2, dialog.y + dialog.height / 2, 1.0)
        }
    }

    @Test
    fun `Escape cancels while the list has the focus`(robot: FxRobot) {
        val chooser = show(robot)
        assertTrue(onFx { chooser.list.isFocused })

        robot.interact { press(chooser, KeyCode.ESCAPE) }

        assertFalse(onFx { chooser.dialog.isShowing })
        assertNull(onFx { chooser.dialog.result })
    }

    @Test
    fun `a double-click below the rows asks nothing and an empty row is neither greyed out nor titled`(robot: FxRobot) {
        // One session and a new one that cannot start: the third row of the list is empty.
        val chooser =
            show(
                robot,
                newSessionProblem = "No folder is open.",
                preselected = 0,
                sessions = listOf("Docker Sandbox 1"),
            )
        val empties =
            onFx {
                chooser.list
                    .lookupAll(".list-cell")
                    .filterIsInstance<ListCell<String>>()
                    .filter { it.isEmpty }
            }

        assertTrue(onFx { empties.any { it.index == 2 } }, "the row at the index after the new session is empty")
        assertTrue(onFx { empties.all { it.text == null && !it.isDisable } })
        robot.interact { click(empties.first(), 2) }

        assertTrue(onFx { chooser.dialog.isShowing })
        assertNull(onFx { chooser.dialog.result })
    }

    @Test
    fun `without a selection Ask is disabled`(robot: FxRobot) {
        val chooser = show(robot)

        robot.interact { chooser.list.selectionModel.clearSelection() }

        assertTrue(onFx { chooser.button(chooser.askType()).isDisable })
    }

    @Test
    fun `only Enter asks, and the list consumes it`(robot: FxRobot) {
        val chooser = show(robot)
        // What bubbles up from the list to the dialog pane: a consumed key does not.
        val reached = mutableListOf<KeyCode>()
        robot.interact { chooser.dialog.dialogPane.addEventHandler(KeyEvent.KEY_PRESSED) { reached += it.code } }

        robot.interact { press(chooser, KeyCode.A) }
        assertTrue(onFx { chooser.dialog.isShowing }, "another key does not ask")
        robot.interact { pressEnter(chooser) }

        assertEquals(listOf(KeyCode.A), reached)
        assertEquals(SessionChoice.Existing(1), onFx { chooser.dialog.result })
    }

    @Test
    fun `Cancel answers nothing and closes`(robot: FxRobot) {
        val chooser = show(robot, preselected = 0)

        robot.interact { chooser.button(ButtonType.CANCEL).fire() }

        assertNull(onFx { chooser.dialog.result })
        assertFalse(onFx { chooser.dialog.isShowing })
    }

    @Test
    fun `chooseSession shows the dialog over the window and returns what Ask answers`(robot: FxRobot) {
        val answer = AtomicReference<SessionChoice?>()
        val answered = CountDownLatch(1)

        // showAndWait runs a nested event loop, so it is started from a later FX event and answered from the test.
        Platform.runLater {
            answer.set(
                FxAskClaudeDialogs { stage }.chooseSession(
                    listOf("Docker Sandbox 1", "Docker Sandbox 2"),
                    "New Session",
                    null,
                    1,
                ),
            )
            answered.countDown()
        }
        try {
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) {
                onFx { Window.getWindows().any { it.isShowing && it !== stage } }
            }
            val window = onFx { Window.getWindows().single { it.isShowing && it !== stage } }
            assertSame(stage, onFx { (window as Stage).owner }, "owned by the editor's window")
            robot.interact {
                val pane = window.scene.root as DialogPane
                assertEquals("Which session should explain this?", pane.headerText)
                (pane.buttonTypes.first { it.text == "Ask" }.let(pane::lookupButton) as Button).fire()
            }
        } finally {
            // A dialog left showing (a failed assertion above) would block the next test.
            onFx { Window.getWindows().filter { it.isShowing && it !== stage }.forEach { (it as Stage).close() } }
        }

        assertTrue(answered.await(5, TimeUnit.SECONDS))
        assertEquals(SessionChoice.Existing(1), answer.get())
    }
}
