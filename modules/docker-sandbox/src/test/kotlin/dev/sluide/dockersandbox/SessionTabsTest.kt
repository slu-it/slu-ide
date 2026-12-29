package dev.sluide.dockersandbox

import dev.sluide.editors.area.EditorTab
import javafx.beans.property.SimpleStringProperty
import javafx.scene.Group
import java.lang.ref.Reference
import java.lang.ref.WeakReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SessionTabsTest {
    private fun tab(name: String) =
        object : EditorTab {
            override val title = SimpleStringProperty(name)
            override val tooltip = name
            override val content = Group()

            override fun toString() = name
        }

    private val programs = mutableMapOf<EditorTab, FakeTerminalProgram>()
    private val sessions = SessionTabs { programs[it] }

    private fun started(name: String) = tab(name).also { programs[it] = FakeTerminalProgram() }.also(sessions::add)

    @Test
    fun `running sessions are listed oldest first`() {
        val tabs = listOf(started("Docker Sandbox 1"), started("Docker Sandbox 2"), started("Docker Sandbox 3"))

        assertEquals(tabs, sessions.running)
    }

    @Test
    fun `a session whose program ended is left out`() {
        val first = started("Docker Sandbox 1")
        val second = started("Docker Sandbox 2")

        programs.getValue(first).ended.set(true)

        assertEquals(listOf(second), sessions.running)
    }

    @Test
    fun `a session's end is told once, when its program ends`() {
        val session = tab("Docker Sandbox 1")
        val program = FakeTerminalProgram().also { programs[session] = it }
        var ends = 0
        sessions.add(session) { ends++ }
        assertEquals(0, ends, "while it runs")

        program.ended.set(true)
        assertEquals(1, ends)

        program.ended.set(false)
        program.ended.set(true)
        assertEquals(1, ends)
    }

    /**
     * A window that never asks for its sessions must not keep its ended ones (their terminals and scrollback). The
     * program stays reachable here, so a listener left on its `ended` would keep the tab too.
     */
    @Test
    fun `a session whose program ended is let go without the list being read`() {
        val program = FakeTerminalProgram()
        val gone = endedSession(program)

        // Poll with a deadline: one System.gc() is only a request.
        val deadline = System.nanoTime() + 5_000_000_000
        while (gone.get() != null && System.nanoTime() < deadline) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(gone.get(), "the tab is still held")
        Reference.reachabilityFence(program)
    }

    private fun endedSession(program: FakeTerminalProgram): WeakReference<EditorTab> {
        val ended = tab("Docker Sandbox 1")
        programs[ended] = program
        sessions.add(ended)
        program.ended.set(true)
        programs.remove(ended)
        return WeakReference(ended)
    }

    @Test
    fun `a tab that is not a terminal's is never listed`() {
        val foreign = tab("Notes")
        sessions.add(foreign)

        assertEquals(emptyList(), sessions.running)
    }

    @Test
    fun `a closed session tab is left out`() {
        val first = started("Docker Sandbox 1")
        val second = started("Docker Sandbox 2")

        programs.remove(first)

        assertEquals(listOf(second), sessions.running)
    }
}
