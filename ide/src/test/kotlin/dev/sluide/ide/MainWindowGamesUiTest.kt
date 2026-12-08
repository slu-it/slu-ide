package dev.sluide.ide

import javafx.scene.Node
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * UI tests of the main window's Games menu: one tab per game, selecting an open tab, the logos and `showTab`
 * (ADR 0131, ADR 0208). Needs a display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MainWindowGamesUiTest : MainWindowUiFixture() {
    @Start
    fun start(stage: Stage) = startView(stage)

    @Test
    fun `Games - choosing a game whose tab is open but not selected selects that tab`(robot: FxRobot) {
        val items = menu(robot, "Games").items.associateBy { it.text }
        robot.interact { items.getValue("Minesweeper").fire() }
        robot.interact { items.getValue("Word Guess").fire() }
        assertEquals("Word Guess", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { items.getValue("Minesweeper").fire() }

        assertEquals(listOf("Minesweeper", "Word Guess"), tabTitles(robot))
        assertEquals("Minesweeper", checkNotNull(editorArea.selectedTab).title.value)
    }

    @Test
    fun `Games - each item opens one tab, a second choice selects it, and show opens it again once closed`(
        robot: FxRobot,
    ) {
        assertEquals(
            listOf(
                "Block Breaker",
                "Doubles",
                "Minesweeper",
                "Mini Golf",
                "Orbit Guard",
                "Pipe Puzzle",
                "Solitaire",
                "Sudoku",
                "Word Guess",
            ),
            menu(robot, "Games").items.map { it.text },
        )
        val gameItems = menu(robot, "Games").items
        assertTrue(gameItems.all { it.graphic != null })
        val byText = gameItems.associateBy { it.text }
        val item = byText.getValue("Minesweeper")
        val wordGuessItem = byText.getValue("Word Guess")
        val doublesItem = byText.getValue("Doubles")
        val sudokuItem = byText.getValue("Sudoku")
        val solitaireItem = byText.getValue("Solitaire")
        val orbitGuardItem = byText.getValue("Orbit Guard")
        val blockBreakerItem = byText.getValue("Block Breaker")
        val miniGolfItem = byText.getValue("Mini Golf")
        val pipePuzzleItem = byText.getValue("Pipe Puzzle")
        robot.interact { robot.lookup(".tree-view").query<Node>().requestFocus() }

        robot.interact { item.fire() }
        robot.interact { item.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Minesweeper"), tabTitles(robot))
        assertEquals("Play Minesweeper while you wait", checkNotNull(editorArea.selectedTab).tooltip)
        // The game's board sits in a scroll pane that adds it to the scene a pulse later; the keys belong to it then.
        eventually(robot) { assertTrue(focusIsInSelectedTab()) }

        robot.interact { editorArea.closeAll() }
        assertEquals(emptyList(), tabTitles(robot))
        robot.interact { minesweepers.single().showTab() }

        assertEquals(listOf("Minesweeper"), tabTitles(robot))
        assertEquals("Play Minesweeper while you wait", checkNotNull(editorArea.selectedTab).tooltip)

        robot.interact { wordGuessItem.fire() }
        robot.interact { wordGuessItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Minesweeper", "Word Guess"), tabTitles(robot))
        assertEquals("Word Guess", checkNotNull(editorArea.selectedTab).title.value)
        eventually(robot) { assertTrue(focusIsInSelectedTab()) }

        robot.interact { editorArea.closeAll() }
        robot.interact { wordGuesses.single().showTab() }

        assertEquals(listOf("Word Guess"), tabTitles(robot))

        robot.interact { doublesItem.fire() }
        robot.interact { doublesItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Word Guess", "Doubles"), tabTitles(robot))
        assertEquals("Doubles", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { doublesGames.single().showTab() }

        assertEquals(listOf("Doubles"), tabTitles(robot))

        robot.interact { sudokuItem.fire() }
        robot.interact { sudokuItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Doubles", "Sudoku"), tabTitles(robot))
        assertEquals("Sudoku", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { sudokuGames.single().showTab() }

        assertEquals(listOf("Sudoku"), tabTitles(robot))

        robot.interact { solitaireItem.fire() }
        robot.interact { solitaireItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Sudoku", "Solitaire"), tabTitles(robot))
        assertEquals("Solitaire", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { solitaireGames.single().showTab() }

        assertEquals(listOf("Solitaire"), tabTitles(robot))

        robot.interact { orbitGuardItem.fire() }
        robot.interact { orbitGuardItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Solitaire", "Orbit Guard"), tabTitles(robot))
        assertEquals("Orbit Guard", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { orbitGuardGames.single().showTab() }

        assertEquals(listOf("Orbit Guard"), tabTitles(robot))

        robot.interact { blockBreakerItem.fire() }
        robot.interact { blockBreakerItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Orbit Guard", "Block Breaker"), tabTitles(robot))
        assertEquals("Block Breaker", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { blockBreakerGames.single().showTab() }

        assertEquals(listOf("Block Breaker"), tabTitles(robot))

        robot.interact { miniGolfItem.fire() }
        robot.interact { miniGolfItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Block Breaker", "Mini Golf"), tabTitles(robot))
        assertEquals("Mini Golf", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { miniGolfGames.single().showTab() }

        assertEquals(listOf("Mini Golf"), tabTitles(robot))

        robot.interact { pipePuzzleItem.fire() }
        robot.interact { pipePuzzleItem.fire() }
        assertNotNull(checkNotNull(editorArea.selectedTab).icon(), "the game tab has its logo")

        assertEquals(listOf("Mini Golf", "Pipe Puzzle"), tabTitles(robot))
        assertEquals("Pipe Puzzle", checkNotNull(editorArea.selectedTab).title.value)

        robot.interact { editorArea.closeAll() }
        robot.interact { pipePuzzleGames.single().showTab() }

        assertEquals(listOf("Pipe Puzzle"), tabTitles(robot))
    }

    private fun focusIsInSelectedTab(): Boolean {
        val content = checkNotNull(editorArea.selectedTab).content
        return generateSequence(editorArea.scene?.focusOwner) { it.parent }.any { it === content }
    }
}
