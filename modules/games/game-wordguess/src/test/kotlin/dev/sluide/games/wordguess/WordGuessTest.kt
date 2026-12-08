package dev.sluide.games.wordguess

import dev.sluide.editors.area.EditorTab
import dev.sluide.projectdata.ProjectDataStore
import javafx.beans.value.ObservableValue
import javafx.beans.value.ObservableValueBase
import javafx.scene.Node
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class WordGuessTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `every tab shows the one round of the window and the game is titled Word Guess with a new logo per call`() {
        val store = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        val preferences = WordGuessPreferences(store, Duration.ZERO, Executor { it.run() })
        val models = mutableListOf<WordGuessModel>()
        val wordGuess =
            WordGuess(preferences) { model ->
                models += model
                FakeTab()
            }

        assertEquals("Word Guess", wordGuess.title)
        assertNotSame(wordGuess.logo(), wordGuess.logo())

        val first = wordGuess.createTab()
        val second = wordGuess.createTab()

        assertNotSame(first, second)
        assertSame(models[0], models[1])
        assertSame(wordGuess.model, models[0])
    }

    private class FakeTab : EditorTab {
        override val title: ObservableValue<String> =
            object : ObservableValueBase<String>() {
                override fun getValue() = "Word Guess"
            }
        override val tooltip = ""
        override val content: Node get() = error("not shown")
    }
}
