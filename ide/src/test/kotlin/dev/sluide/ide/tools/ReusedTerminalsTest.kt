package dev.sluide.ide.tools

import dev.sluide.editors.area.EditorTab
import javafx.beans.property.SimpleStringProperty
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame

class ReusedTerminalsTest {
    private class FakeTab(
        name: String,
        val terminal: Boolean = true,
    ) : EditorTab {
        override val title: ObservableValue<String> = SimpleStringProperty(name)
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
            tabs = { tabs.toList() },
            isTerminal = { (it as FakeTab).terminal },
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
            confirmStop = {
                questions += it
                answer
            },
        )

    private fun start(name: String): () -> EditorTab =
        {
            FakeTab(name).also { events += "start $name" }
        }

    @Test
    fun `without a tab of that name a new one opens, whatever other tabs are open`() {
        tabs += FakeTab("Run other")
        tabs += FakeTab("Run demo", terminal = false)

        reused.run("Run demo", start("Run demo"))

        assertEquals(listOf("start Run demo", "open Run demo"), events)
        assertEquals(3, tabs.size)
        assertEquals(emptyList(), questions)
    }

    @Test
    fun `an ended tab is closed and replaced on its side without asking`() {
        val old =
            FakeTab("Run demo (exited 101)").also {
                tabs += it
                ended += it
                rightSide[it] = true
            }

        reused.run("Run demo", start("Run demo"))

        assertEquals(listOf("close Run demo (exited 101)", "start Run demo", "open Run demo right"), events)
        assertEquals(listOf("Run demo"), tabs.map { it.title.value })
        assertFalse(old in tabs)
        assertEquals(emptyList(), questions)
    }

    @Test
    fun `an ended tab on the left is replaced on the left`() {
        FakeTab("Run demo (exited)").also {
            tabs += it
            ended += it
            rightSide[it] = false
        }

        reused.run("Run demo", start("Run demo"))

        assertEquals("open Run demo left", events.last())
    }

    @Test
    fun `a tab that is not on a side is replaced by a plain open`() {
        FakeTab("Run demo (exited)").also {
            tabs += it
            ended += it
        }

        reused.run("Run demo", start("Run demo"))

        assertEquals("open Run demo", events.last())
    }

    @Test
    fun `a running tab asks and is replaced on yes`() {
        FakeTab("Run demo").also {
            tabs += it
            rightSide[it] = true
        }
        answer = true

        reused.run("Run demo", start("Run demo"))

        assertEquals(listOf("Run demo"), questions)
        assertEquals(listOf("close Run demo", "start Run demo", "open Run demo right"), events)
    }

    @Test
    fun `a running tab stays and nothing starts on no`() {
        val running = FakeTab("Run demo").also { tabs += it }
        answer = false

        reused.run("Run demo", start("Run demo"))

        assertEquals(listOf("Run demo"), questions)
        assertEquals(emptyList(), events)
        assertSame(running, tabs.single())
    }

    @ParameterizedTest
    @CsvSource(
        "Run demo,Run demo,true",
        "Run demo (exited),Run demo,true",
        "Run demo (exited 101),Run demo,true",
        "Run demo (exited),Run,false",
        "Run demo 2,Run demo,false",
        "Run demo (exiting),Run demo,false",
        "Run demo (exited 1) x,Run demo,false",
        "Run other,Run demo,false",
    )
    fun `a title is a tab's name with or without its exit note`(
        title: String,
        name: String,
        expected: Boolean,
    ) {
        assertEquals(expected, isTitled(title, name), "$title / $name")
    }
}
