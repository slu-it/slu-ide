package dev.sluide.games.minigolf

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

class MiniGolfTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `every tab shows the one round of the window and the game is titled Mini Golf with a new logo per call`() {
        val store = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        val preferences = MiniGolfPreferences(store, Duration.ZERO, Executor { it.run() })
        val models = mutableListOf<MiniGolfModel>()
        val miniGolf =
            MiniGolf(preferences) { model ->
                models += model
                FakeTab()
            }

        assertEquals("Mini Golf", miniGolf.title)
        assertNotSame(miniGolf.logo(), miniGolf.logo())

        val first = miniGolf.createTab()
        val second = miniGolf.createTab()

        assertNotSame(first, second)
        assertSame(models[0], models[1])
        assertSame(miniGolf.model, models[0])
    }

    private class FakeTab : EditorTab {
        override val title: ObservableValue<String> =
            object : ObservableValueBase<String>() {
                override fun getValue() = "Mini Golf"
            }
        override val tooltip = ""
        override val content: Node get() = error("not shown")
    }
}
