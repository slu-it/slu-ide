package dev.sluide.ide.tools

import dev.sluide.editors.area.EditorTab
import javafx.beans.property.SimpleStringProperty
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import javafx.scene.control.ButtonType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ReusedTerminalsTest {
    private class FakeTab(
        name: String,
    ) : EditorTab {
        /** Like a terminal tab's, it changes once the command ended. */
        val name = SimpleStringProperty(name)
        override val title: ObservableValue<String> = this.name
        override val tooltip = name
        override val content: Node get() = error("not shown")
    }

    private val tabs = mutableListOf<EditorTab>()
    private val ended = mutableSetOf<EditorTab>()
    private val rightSide = mutableMapOf<EditorTab, Boolean>()
    private val events = mutableListOf<String>()
    private val questions = mutableListOf<String>()
    private var answer = false

    private val reused =
        ReusedTerminals(
            isOpen = { it in tabs },
            hasEnded = { it in ended },
            isOnRight = { rightSide[it] },
            close = {
                tabs.remove(it)
                events += "close ${it.title.value}"
            },
            open = {
                tabs += it
                events += "open ${it.title.value}"
            },
            openOnSide = { tab, right ->
                tabs += tab
                events += "open ${tab.title.value} ${if (right) "right" else "left"}"
            },
        )

    private fun run(name: String = "Run demo") =
        reused.run(
            name,
            {
                questions += name
                answer
            },
        ) { FakeTab(name).also { events += "start $name" } }

    /** The tab [run] opened last, as the user sees it after its command ended with [note]. */
    private fun end(
        note: String,
        right: Boolean? = null,
    ): EditorTab =
        tabs.last().also {
            (it as FakeTab).name.value = "Run demo $note"
            ended += it
            right?.let { side -> rightSide[it] = side }
        }

    @Test
    fun `without an earlier run a new tab opens, whatever other tabs are open`() {
        tabs += FakeTab("Run other")

        run()

        assertEquals(listOf("start Run demo", "open Run demo"), events)
        assertEquals(2, tabs.size)
        assertEquals(emptyList(), questions)
    }

    @Test
    fun `a tab that has the name's title but was not opened by it is left alone`() {
        tabs += FakeTab("Run demo")

        run()

        assertEquals(emptyList(), questions)
        assertEquals(listOf("start Run demo", "open Run demo"), events)
        assertEquals(2, tabs.size)
    }

    @Test
    fun `an ended tab, whatever its title says now, is replaced on its side without asking`() {
        run()
        val old = end("(exited 101)", right = true)
        events.clear()

        run()

        assertEquals(listOf("start Run demo", "close Run demo (exited 101)", "open Run demo right"), events)
        assertFalse(old in tabs)
        assertEquals(1, tabs.size)
        assertEquals(emptyList(), questions)
    }

    @Test
    fun `an ended tab on the left is replaced on the left`() {
        run()
        end("(exited)", right = false)

        run()

        assertEquals("open Run demo left", events.last())
    }

    @Test
    fun `a tab that is not on a side is replaced by a plain open`() {
        run()
        end("(exited)")

        run()

        assertEquals("open Run demo", events.last())
    }

    @Test
    fun `an ended tab stays when the new run cannot be started`() {
        run()
        val old = end("(exited 1)")
        events.clear()

        assertFailsWith<IllegalStateException> { reused.run("Run demo", { false }) { error("no shell") } }

        assertSame(old, tabs.single())
        assertEquals(emptyList(), events)
    }

    @Test
    fun `a running tab asks and is closed before the new one starts, on yes`() {
        run()
        rightSide[tabs.single()] = true
        answer = true
        events.clear()

        run()

        assertEquals(listOf("Run demo"), questions)
        assertEquals(listOf("close Run demo", "start Run demo", "open Run demo right"), events)
    }

    @Test
    fun `a running tab closed for a new run that cannot be started is not held on to`() {
        run()
        answer = true

        assertFailsWith<IllegalStateException> { reused.run("Run demo", { answer }) { error("no shell") } }

        assertEquals(emptyList(), tabs)
        assertEquals(emptySet(), reused.held)
    }

    @Test
    fun `a running tab stays and nothing starts on no`() {
        run()
        val running = tabs.single()
        events.clear()

        run()

        assertEquals(listOf("Run demo"), questions)
        assertEquals(emptyList(), events)
        assertSame(running, tabs.single())
    }

    @Test
    fun `a closed tab is not reused`() {
        run()
        tabs.clear()
        events.clear()

        run()

        assertEquals(emptyList(), questions)
        assertEquals(listOf("start Run demo", "open Run demo"), events)
    }

    @Test
    fun `a closed tab is not held on to, whichever name runs next`() {
        run("Run a")
        run("Run b")
        tabs.removeAll { (it as FakeTab).name.value == "Run a" }

        run("Run b")
        assertEquals(setOf("Run b"), reused.held)
    }

    @Test
    fun `each name has its own tab`() {
        run("Run a")
        run("Run b")

        assertEquals(2, tabs.size)
        assertEquals(emptyList(), questions)
    }

    @Test
    fun `only Stop and Run stops the run`() {
        assertTrue(stopAnswer(STOP_AND_RUN))
        assertFalse(stopAnswer(ButtonType.CANCEL))
        assertFalse(stopAnswer(null))
    }
}
