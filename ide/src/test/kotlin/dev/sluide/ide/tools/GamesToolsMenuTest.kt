package dev.sluide.ide.tools

import dev.sluide.editors.area.EditorTab
import dev.sluide.games.Game
import javafx.beans.property.SimpleStringProperty
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import javafx.scene.shape.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GamesToolsMenuTest {
    private class FakeTab(
        name: String,
    ) : EditorTab {
        override val title: ObservableValue<String> = SimpleStringProperty(name)
        override val tooltip = name
        override val content: Node get() = error("not shown")
    }

    private class FakeGame(
        override val title: String,
    ) : Game {
        val tabs = mutableListOf<EditorTab>()
        val logos = mutableListOf<Node>()
        override var showTab: () -> Unit = {}

        override fun createTab(): EditorTab = FakeTab(title).also { tabs += it }

        override fun logo(): Node = Rectangle(16.0, 16.0).also { logos += it }
    }

    private val opened = mutableListOf<EditorTab>()

    private fun menu(vararg games: FakeGame) = gamesToolsMenu(games.toList(), { opened.toList() }, { opened += it }, {})

    @Test
    fun `the tools are sorted by title ignoring case, whatever order the games arrive in`() {
        val menu = menu(FakeGame("sudoku"), FakeGame("Doubles"), FakeGame("Word Guess"), FakeGame("block Breaker"))

        assertEquals(listOf("block Breaker", "Doubles", "sudoku", "Word Guess"), menu.tools.map { it.title })
        assertEquals("Games", menu.menu().text)
    }

    @Test
    fun `a tool takes its title, tab and logo from its own game`() {
        val first = FakeGame("Alpha")
        val second = FakeGame("Beta")
        val menu = menu(second, first)
        val (alphaTool, betaTool) = menu.tools

        val alphaTab = alphaTool.createTab()
        val betaLogo = betaTool.graphic?.invoke()

        assertEquals(listOf("Alpha", "Beta"), listOf(alphaTool.title, betaTool.title))
        assertEquals(listOf(alphaTab), first.tabs)
        assertTrue(second.tabs.isEmpty())
        assertSame(betaLogo, second.logos.single())
        assertTrue(first.logos.isEmpty())
    }

    @Test
    fun `a game's showTab opens its own tool and no other`() {
        val alpha = FakeGame("Alpha")
        val beta = FakeGame("Beta")
        menu(alpha, beta)

        beta.showTab()

        assertEquals(emptyList(), alpha.tabs)
        assertEquals(1, beta.tabs.size)
        assertEquals(beta.tabs, opened)

        alpha.showTab()
        assertEquals(1, alpha.tabs.size)
        assertEquals(listOf(beta.tabs.single(), alpha.tabs.single()), opened)
    }
}
