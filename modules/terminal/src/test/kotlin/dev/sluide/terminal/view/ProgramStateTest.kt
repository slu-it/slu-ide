package dev.sluide.terminal.view

import javafx.beans.property.SimpleBooleanProperty
import javafx.util.Subscription
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProgramStateTest {
    /** What the state handed to `runLater`, run by [runQueued] the way the FX thread would, in order. */
    private val queued = ArrayDeque<Runnable>()
    private val sent = mutableListOf<String>()
    private val ended = SimpleBooleanProperty()
    private val state =
        ProgramState(
            screen = { listOf("line 1", "", "line 3") },
            send = { sent += it },
            ended = ended,
            runLater = queued::addLast,
        )

    private fun runQueued() {
        while (queued.isNotEmpty()) queued.removeFirst().run()
    }

    @Test
    fun `the window title reaches the FX thread through runLater, the last one set wins`() {
        state.titleSet("✳ Claude Code")
        assertEquals("", state.windowTitle.value, "not set on the emulator thread")

        runQueued()
        assertEquals("✳ Claude Code", state.windowTitle.value)

        state.titleSet("other")
        state.titleSet("last")
        runQueued()
        assertEquals("last", state.windowTitle.value)
    }

    @Test
    fun `bracketed paste reaches the FX thread through runLater`() {
        state.bracketedPasteSet(true)
        assertFalse(state.bracketedPaste.value, "not set on the emulator thread")

        runQueued()
        assertTrue(state.bracketedPaste.value)

        state.bracketedPasteSet(false)
        runQueued()
        assertFalse(state.bracketedPaste.value)
    }

    @Test
    fun `many screen changes before the FX thread runs make one call, a later change another`() {
        var calls = 0
        state.onScreenChanged { calls++ }

        repeat(5) { state.screenChanged() }
        assertEquals(0, calls, "not called on the emulator thread")
        runQueued()
        assertEquals(1, calls)

        state.screenChanged()
        runQueued()
        assertEquals(2, calls)
    }

    @Test
    fun `a screen action sees the mode reported before the screen change, also one reported after the first change`() {
        val seen = mutableListOf<Boolean>()
        state.onScreenChanged { seen += state.bracketedPaste.value }

        // The second change is coalesced into the first one's call, which runs before the mode's runnable.
        state.screenChanged()
        state.bracketedPasteSet(true)
        state.screenChanged()
        runQueued()

        assertEquals(listOf(true), seen)
    }

    @Test
    fun `a screen action sees the title reported before the screen change, also one reported after the first change`() {
        val seen = mutableListOf<String>()
        state.onScreenChanged { seen += state.windowTitle.value }

        state.screenChanged()
        state.titleSet("✳ Claude Code")
        state.screenChanged()
        runQueued()

        assertEquals(listOf("✳ Claude Code"), seen)
    }

    @Test
    fun `a title or mode runnable never puts back an older value than the screen change applied`() {
        state.screenChanged()
        state.titleSet("old")
        state.bracketedPasteSet(true)
        state.titleSet("new")
        state.bracketedPasteSet(false)

        queued.removeFirst().run() // the screen change
        assertEquals("new", state.windowTitle.value)
        assertFalse(state.bracketedPaste.value)
        queued.removeFirst().run() // "old"
        assertEquals("new", state.windowTitle.value)
        queued.removeFirst().run() // true
        assertFalse(state.bracketedPaste.value)
    }

    @Test
    fun `every subscribed action is called until it unsubscribes`() {
        val calls = mutableListOf<String>()
        val first = state.onScreenChanged { calls += "first" }
        state.onScreenChanged { calls += "second" }

        state.screenChanged()
        runQueued()
        assertEquals(listOf("first", "second"), calls)

        first.unsubscribe()
        state.screenChanged()
        runQueued()
        assertEquals(listOf("first", "second", "second"), calls)
    }

    @Test
    fun `a screen change reported while the actions run gets a call of its own`() {
        var calls = 0
        state.onScreenChanged { if (++calls == 1) state.screenChanged() }

        state.screenChanged()
        runQueued()

        assertEquals(2, calls)
    }

    @Test
    fun `an action may unsubscribe itself while it is called, the others are still called`() {
        val calls = mutableListOf<String>()
        lateinit var once: Subscription
        once =
            state.onScreenChanged {
                calls += "once"
                once.unsubscribe()
            }
        state.onScreenChanged { calls += "always" }

        state.screenChanged()
        runQueued()
        state.screenChanged()
        runQueued()

        assertEquals(listOf("once", "always", "always"), calls)
    }

    @Test
    fun `after close no action is called, also not for a change reported before`() {
        var calls = 0
        state.onScreenChanged { calls++ }

        state.screenChanged()
        state.close()
        runQueued()
        state.screenChanged()
        runQueued()

        assertEquals(0, calls)
    }

    @Test
    fun `an action subscribed after close is never called`() {
        var calls = 0
        state.close()
        state.onScreenChanged { calls++ }

        state.screenChanged()
        runQueued()

        assertEquals(0, calls)
    }

    @Test
    fun `screen lines and paste go to the view`() {
        assertEquals(listOf("line 1", "", "line 3"), state.screenLines())

        state.paste("a\nb")
        assertEquals(listOf("a\nb"), sent)
    }
}
