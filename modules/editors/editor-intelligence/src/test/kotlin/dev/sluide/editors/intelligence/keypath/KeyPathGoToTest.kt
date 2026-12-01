package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathSource
import dev.sluide.editors.intelligence.KeyPathTarget
import dev.sluide.editors.intelligence.binding.SourcePosition
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration

/**
 * What Enter in the Go to field does: nothing for an empty query, a found target closes the field and moves the caret
 * (recorded for Back), a miss keeps it open with the message, a stale index is run first and a changed text says so. The
 * field is a fake view; the indexing and the delays are run by hand.
 */
class KeyPathGoToTest {
    private val file = Path.of("/p/a.json")
    private val editor = FakeCodeEditor(file, "ab\ncd\nef")
    private val tasks = ArrayDeque<Runnable>()
    private val dispatched = ArrayDeque<Runnable>()
    private val recorded = mutableListOf<Pair<SourcePosition, SourcePosition>>()

    /** The queries the lookup was asked, with the caret they were asked near. */
    private val asked = mutableListOf<Pair<String, Int>>()

    private val lookup =
        object : KeyPathLookup {
            override fun at(offset: Int): KeyPathPlace? = null

            override fun find(
                query: String,
                near: Int,
            ): KeyPathTarget {
                asked += query to near
                return if (query == ".cd") KeyPathTarget.Found(3) else KeyPathTarget.NotFound("Not found: $query")
            }
        }

    private val keyPaths =
        KeyPathEditor(
            editor,
            "JSON",
            KeyPathSource { _, _, _ -> lookup },
            tasks::addLast,
            dispatched::addLast,
            { _: Duration, _: () -> Unit -> AutoCloseable {} },
            { from, to -> recorded += from to to },
        ) {}

    /** A field that records what it was told. */
    private class FakeView : GoToView {
        override var isShowing = false
        var hasPlace = true
        var title: String? = null
        var submit: (String) -> Unit = {}
        var problem: String? = null

        var chordHeld = false

        override fun show(
            title: String,
            submit: (String) -> Unit,
            chordHeld: Boolean,
        ): Boolean {
            if (!hasPlace) return false
            this.chordHeld = chordHeld
            isShowing = true
            this.title = title
            this.submit = submit
            return true
        }

        override fun showProblem(text: String?) {
            problem = text
        }

        override fun hide() {
            isShowing = false
        }
    }

    private val view = FakeView()
    private val goTo = KeyPathGoTo(editor, keyPaths, view)

    private fun settle() {
        while (tasks.isNotEmpty() || dispatched.isNotEmpty()) {
            tasks.removeFirstOrNull()?.run()
            dispatched.removeFirstOrNull()?.run()
        }
    }

    private fun opened() {
        settle()
        assertTrue(goTo.open())
    }

    @Test
    fun `opening shows the field titled after the format`() {
        settle()

        assertTrue(goTo.open())

        assertTrue(view.isShowing)
        assertEquals("Go to JSON Path", view.title)
    }

    @Test
    fun `opening without a place for the field says so`() {
        settle()
        view.hasPlace = false

        assertFalse(goTo.open())
        assertFalse(view.isShowing)
    }

    @Test
    fun `the field is told whether the keys that opened it are still down`() {
        settle()

        assertTrue(goTo.open())
        assertFalse(view.chordHeld, "opened from a menu")
        assertTrue(goTo.open(chordHeld = true))
        assertTrue(view.chordHeld, "opened by a key binding")
    }

    @Test
    fun `an empty or blank query does nothing`() {
        opened()

        view.submit("")
        view.submit("  ")

        assertEquals(emptyList(), asked)
        assertTrue(view.isShowing)
    }

    @Test
    fun `a found target closes the field, moves the caret there and records the jump`() {
        opened()
        editor.caret = 1

        view.submit(" .cd ")

        assertEquals(listOf(".cd" to 1), asked, "the trimmed query, near the caret")
        assertFalse(view.isShowing)
        assertEquals(listOf(3), editor.caretMoves)
        assertEquals(listOf(SourcePosition(file, 0, 1) to SourcePosition(file, 1, 0)), recorded)
    }

    @Test
    fun `a miss keeps the field open with the message and moves nothing`() {
        opened()

        view.submit(".zz")

        assertEquals("Not found: .zz", view.problem)
        assertTrue(view.isShowing)
        assertEquals(emptyList(), editor.caretMoves)
        assertEquals(emptyList(), recorded)
    }

    @Test
    fun `on a stale index the query waits for the run and then acts`() {
        opened()
        editor.edit(0, 0, "x")
        editor.caretMoves.clear()

        view.submit(".cd")
        assertEquals(emptyList(), asked, "nothing before the index arrives")
        settle()

        assertEquals(listOf(3), editor.caretMoves)
        assertFalse(view.isShowing)
    }

    @Test
    fun `a text that changes while the query waits says to try again and keeps the field`() {
        opened()
        editor.edit(0, 0, "x")
        view.submit(".cd")

        editor.edit(0, 0, "y")
        settle()

        assertEquals("The text changed. Try again.", view.problem)
        assertTrue(view.isShowing)
        assertEquals(emptyList(), asked)
    }

    @Test
    fun `of two queries waiting for the index only the later one is answered`() {
        opened()
        editor.edit(0, 0, "x")
        editor.caretMoves.clear()

        view.submit(".cd")
        view.submit(".zz")
        settle()

        assertEquals(listOf(".zz"), asked.map { it.first })
        assertEquals("Not found: .zz", view.problem)
        assertEquals(emptyList(), editor.caretMoves)
    }

    @Test
    fun `an answer for an older opening does nothing though the field was opened and a query sent since`() {
        opened()
        editor.edit(0, 0, "x")
        editor.caretMoves.clear()
        view.submit(".cd")

        view.hide()
        assertTrue(goTo.open())
        view.submit(".zz")
        settle()

        assertEquals(listOf(".zz"), asked.map { it.first })
        assertEquals(emptyList(), editor.caretMoves)
    }

    @Test
    fun `the earlier of three queries is not answered though the field was opened again between`() {
        opened()
        editor.edit(0, 0, "x")
        editor.caretMoves.clear()

        view.submit(".cd")
        view.submit(".zz")
        assertTrue(goTo.open())
        view.submit(".yy")
        settle()

        assertEquals(listOf(".yy"), asked.map { it.first })
        assertEquals("Not found: .yy", view.problem)
        assertEquals(emptyList(), editor.caretMoves)
    }

    @Test
    fun `an answer arriving after the field was closed does nothing`() {
        opened()
        editor.edit(0, 0, "x")
        editor.caretMoves.clear()
        view.submit(".cd")

        view.hide()
        settle()

        assertEquals(emptyList(), editor.caretMoves)
        assertEquals(emptyList(), recorded)
    }
}
