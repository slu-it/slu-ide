package dev.sluide.games.orbitguard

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

class OrbitGuardTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `every tab shows the one game of the window and the game is titled Orbit Guard with a new logo per call`() {
        val store = ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList())
        val preferences = OrbitGuardPreferences(store, Duration.ZERO, Executor { it.run() })
        val models = mutableListOf<OrbitGuardModel>()
        val orbitGuard =
            OrbitGuard(preferences) { model ->
                models += model
                FakeTab()
            }

        assertEquals("Orbit Guard", orbitGuard.title)
        assertNotSame(orbitGuard.logo(), orbitGuard.logo())

        val first = orbitGuard.createTab()
        val second = orbitGuard.createTab()

        assertNotSame(first, second)
        assertSame(models[0], models[1])
        assertSame(orbitGuard.model, models[0])
    }

    private class FakeTab : EditorTab {
        override val title: ObservableValue<String> =
            object : ObservableValueBase<String>() {
                override fun getValue() = "Orbit Guard"
            }
        override val tooltip = ""
        override val content: Node get() = error("not shown")
    }
}
