package dev.sluide.games.blockbreaker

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

class BlockBreakerTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `every tab shows the one game of the window and the game is titled Block Breaker with a new logo per call`() {
        val store = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        val preferences = BlockBreakerPreferences(store, Duration.ZERO, Executor { it.run() })
        val models = mutableListOf<BlockBreakerModel>()
        val blockBreaker =
            BlockBreaker(preferences) { model ->
                models += model
                FakeTab()
            }

        assertEquals("Block Breaker", blockBreaker.title)
        assertNotSame(blockBreaker.logo(), blockBreaker.logo())

        val first = blockBreaker.createTab()
        val second = blockBreaker.createTab()

        assertNotSame(first, second)
        assertSame(models[0], models[1])
        assertSame(blockBreaker.model, models[0])
    }

    private class FakeTab : EditorTab {
        override val title: ObservableValue<String> =
            object : ObservableValueBase<String>() {
                override fun getValue() = "Block Breaker"
            }
        override val tooltip = ""
        override val content: Node get() = error("not shown")
    }
}
