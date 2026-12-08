package dev.sluide.games.wordguess.ui

import dev.sluide.games.common.GameZoomPreferences
import dev.sluide.games.common.ZoomRange
import dev.sluide.games.common.ui.firePress
import dev.sluide.games.common.ui.keyPress
import dev.sluide.games.common.ui.toolbarIn
import dev.sluide.games.common.ui.toolbarShape
import dev.sluide.games.wordguess.KeyboardKey
import dev.sluide.games.wordguess.Language
import dev.sluide.games.wordguess.WordGuessModel
import dev.sluide.games.wordguess.WordGuessPreferences
import dev.sluide.games.wordguess.WordList
import dev.sluide.projectdata.ProjectDataStore
import javafx.event.Event
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.Executor
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Each connection of the Word Guess view to its model needs a scene: key events with the focus, the colours that
 * come from style classes, clicks on the on-screen keys and the language menu. Needs a display.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class WordGuessViewUiTest {
    @TempDir
    lateinit var dir: Path

    private lateinit var model: WordGuessModel
    private lateinit var zoomPreferences: GameZoomPreferences
    private lateinit var view: WordGuessView
    private lateinit var stage: Stage

    @Start
    fun start(stage: Stage) {
        this.stage = stage
        val store = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        val preferences = WordGuessPreferences(store, Duration.ZERO, Executor { it.run() })
        val english = WordList(listOf("CRANE"), setOf("CRANE", "SLATE"))
        val german = WordList(listOf("BÜHNE"), setOf("BÜHNE"))
        model = WordGuessModel(preferences, { if (it == Language.EN) english else german }, Random(1))
        zoomPreferences = GameZoomPreferences(store, Duration.ZERO, Executor { it.run() })
        view = WordGuessView(model, zoomPreferences)
        stage.scene = Scene(view.node as Parent, 600.0, 700.0)
        // The primary stage is shared by the UI test classes; a size set by an earlier test would outlive the scene.
        stage.sizeToScene()
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(block).get()

    @Test
    fun `the toolbar is one group per feature, the zoom group last`() {
        assertEquals(
            "#wg-language | Next Word || zoom",
            fx { toolbarShape(toolbarIn(view.node, "wg-toolbar")) },
        )
    }

    private fun typeKeys(
        robot: FxRobot,
        text: String,
    ) = robot.interact {
        text.forEach {
            Event.fireEvent(
                view.grid,
                KeyEvent(KeyEvent.KEY_TYPED, "$it", "", KeyCode.UNDEFINED, false, false, false, false),
            )
        }
    }

    private fun press(
        robot: FxRobot,
        code: KeyCode,
    ) = robot.interact {
        Event.fireEvent(view.grid, KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false))
    }

    private fun tiles(row: Int) = fx { (view.grid.children[row] as HBox).children.map { it as Label } }

    private fun statusOf(row: Int) = tiles(row).map { l -> fx { l.styleClass.last() } }

    @Test
    fun `a guess colours the tiles of its row and the keys of its letters`(robot: FxRobot) {
        typeKeys(robot, "slate")
        assertEquals(listOf("wg-typed"), fx { tiles(0)[0].styleClass.drop(1) })

        press(robot, KeyCode.ENTER)

        // CRANE against SLATE: A and E are in place, nothing else is in the word.
        assertEquals(
            listOf("wg-absent", "wg-absent", "wg-correct", "wg-absent", "wg-correct"),
            statusOf(0),
        )
        assertTrue("wg-correct" in fx { view.keyboard.keyOf('A')!!.styleClass })
        assertTrue("wg-absent" in fx { view.keyboard.keyOf('S')!!.styleClass })
        assertTrue("wg-unknown" in fx { view.keyboard.keyOf('Q')!!.styleClass })
    }

    @Test
    fun `clicking an on-screen key types and leaves the focus on the grid`(robot: FxRobot) {
        robot.interact { view.languageMenu.requestFocus() }

        robot.interact { view.keyboard.keyOf('Q')!!.fire() }

        assertEquals("Q", fx { model.input })
        assertSame(view.grid, fx { stage.scene.focusOwner })
        assertFalse(fx { view.keyboard.keyOf('Q')!!.isFocusTraversable })
    }

    @Test
    fun `the on-screen Backspace and Enter keys delete and submit`(robot: FxRobot) {
        "CRANE".forEach { c -> robot.interact { view.keyboard.keyOf(c)!!.fire() } }
        robot.interact { view.keyboard.keyOf(KeyboardKey.Backspace)!!.fire() }
        assertEquals("CRAN", fx { model.input })

        robot.interact { view.keyboard.keyOf('E')!!.fire() }
        robot.interact { view.keyboard.keyOf(KeyboardKey.Enter)!!.fire() }

        assertEquals("Solved in 1 of 6 — Enter for the next word", fx { view.status.text })
    }

    @Test
    fun `Backspace and F2 reach the model and the status line`(robot: FxRobot) {
        typeKeys(robot, "ab")
        press(robot, KeyCode.BACK_SPACE)
        assertEquals("A", fx { model.input })

        press(robot, KeyCode.F2)

        assertEquals("Skipped: the word was CRANE", fx { view.status.text })
        assertEquals("", fx { model.input })
    }

    @Test
    fun `the Next Word button skips the round and returns the focus to the grid`(robot: FxRobot) {
        robot.interact { view.languageMenu.requestFocus() }

        robot.interact { view.nextWordButton.fire() }

        assertEquals("Skipped: the word was CRANE", fx { view.status.text })
        assertSame(view.grid, fx { stage.scene.focusOwner })
    }

    @Test
    fun `a rejected word keeps the letters of the row and shakes it`(robot: FxRobot) {
        typeKeys(robot, "zzzzz")

        // Read while the short shake still runs: on a slow runner it could be over by the next FX round trip.
        val shaking =
            fx {
                Event.fireEvent(
                    view.grid,
                    KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false),
                )
                view.grid.isShaking
            }

        assertTrue(shaking)
        assertEquals("Not in the word list", fx { view.status.text })
        assertEquals(listOf("Z", "Z", "Z", "Z", "Z"), fx { tiles(0).map { it.text } })
    }

    @Test
    fun `choosing Deutsch shows the german keyboard and a new round`(robot: FxRobot) {
        assertNull(fx { view.keyboard.keyOf('Ä') })
        robot.interact { view.languageMenu.requestFocus() }

        robot.interact {
            view.languageMenu.items
                .first { it.text == "Deutsch" }
                .fire()
        }

        assertNotNull(fx { view.keyboard.keyOf('Ä') })
        assertEquals("Deutsch", fx { view.languageMenu.text })
        assertEquals("Guess 1 of 6", fx { view.status.text })
        assertEquals(Language.DE, fx { model.language })
        assertSame(view.grid, fx { stage.scene.focusOwner })
    }

    @Test
    fun `typing with the Shortcut key is left to the menu accelerators`(robot: FxRobot) {
        val event = KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, true, false, false)
        robot.interact { Event.fireEvent(view.grid, event) }

        assertFalse(event.isConsumed)
    }

    @Test
    fun `focusing the tab content hands the focus to the grid`(robot: FxRobot) {
        robot.interact { view.languageMenu.requestFocus() }
        assertFalse(fx { view.grid.isFocused })

        robot.interact { view.node.requestFocus() }

        assertSame(view.grid, fx { stage.scene.focusOwner })
    }

    @Test
    fun `a mouse press on the empty area around the grid leaves the focus on the grid`(robot: FxRobot) {
        robot.interact { view.languageMenu.requestFocus() }
        assertFalse(fx { view.grid.isFocused })

        robot.interact { firePress(view.node.lookup(".scroll-pane")) }

        assertSame(view.grid, fx { stage.scene.focusOwner })
    }

    @Test
    fun `focusing the content of a new view focuses its grid once the scroll pane has put it in the scene`(
        robot: FxRobot,
    ) {
        val other = TextField()
        val root = VBox(other)
        robot.interact {
            stage.scene.root = root
            other.requestFocus()
        }
        val fresh = WordGuessView(model, zoomPreferences)

        // Added and focused in one turn, before the layout pulse: the grid is not in the scene yet.
        robot.interact {
            root.children += fresh.node
            assertNull(fresh.grid.scene)
            fresh.node.requestFocus()
        }

        assertSame(fresh.grid, fx { stage.scene.focusOwner })
    }

    @Test
    fun `a mouse press on a tile focuses the grid`(robot: FxRobot) {
        robot.interact { view.languageMenu.requestFocus() }
        val tile = fx { tiles(0)[0] }
        robot.interact {
            Event.fireEvent(
                tile,
                MouseEvent(
                    MouseEvent.MOUSE_PRESSED,
                    1.0,
                    1.0,
                    1.0,
                    1.0,
                    MouseButton.PRIMARY,
                    1,
                    false,
                    false,
                    false,
                    false,
                    true,
                    false,
                    false,
                    false,
                    false,
                    true,
                    null,
                ),
            )
        }
        assertSame(view.grid, fx { stage.scene.focusOwner })
    }

    @Test
    fun `the tiles follow the size of the window`(robot: FxRobot) {
        val large = fx { tiles(0)[0].width }

        robot.interact {
            stage.width = 380.0
            stage.height = 520.0
        }
        WaitForAsyncUtils.waitForFxEvents()

        assertTrue(fx { tiles(0)[0].width } < large)
    }

    @Test
    fun `a disposed view leaves the model to the view that took it over`(robot: FxRobot) {
        lateinit var second: WordGuessView
        robot.interact {
            second = WordGuessView(model, zoomPreferences)
            view.dispose()
            stage.scene.root = second.node as Parent
        }

        typeKeys(robot, "a")
        assertEquals("A", fx { (second.grid.children[0] as HBox).children.map { (it as Label).text }[0] })
        assertEquals("", fx { tiles(0)[0].text })

        robot.interact { second.dispose() }
        robot.interact { model.type('b') }
        assertEquals("A", fx { (second.grid.children[0] as HBox).children.map { (it as Label).text }.joinToString("") })
    }

    @Test
    fun `the zoom resizes grid and keyboard together, is saved and scrolls above Fit`(robot: FxRobot) {
        fun layoutNow() =
            fx {
                view.node.scene.root
                    .layout()
            }

        fun tile(): Double {
            layoutNow()
            return fx { tiles(0)[0].minWidth }
        }

        fun key(): Double = fx { view.keyboard.keyOf('Q')!!.minHeight }
        val fit = tile()
        val fitKey = key()

        // At the grid: the keys work anywhere in the tab.
        robot.interact { Event.fireEvent(view.grid, keyPress(KeyCode.PLUS)) }
        assertTrue(tile() > fit)
        robot.interact { Event.fireEvent(view.grid, keyPress(KeyCode.DIGIT0)) }
        assertEquals(fit, tile())

        robot.interact { view.zoomControls.zoomTo(2.0) }
        assertEquals(2 * fit, tile())
        assertEquals(2 * fitKey, key())
        assertEquals(2.0, fx { zoomPreferences.zoom("wordGuess", ZoomRange.ABOVE_FIT) })
        // The content outgrows the viewport: the scroll pane scrolls.
        assertTrue(fx { view.scrollPane.content.layoutBounds.width > view.scrollPane.viewportBounds.width })
        assertTrue(fx { view.scrollPane.content.layoutBounds.height > view.scrollPane.viewportBounds.height })

        val next = fx { WordGuessView(model, zoomPreferences).also { it.dispose() } }
        assertEquals(2.0, fx { next.zoomControls.zoom.get() })
    }
}
