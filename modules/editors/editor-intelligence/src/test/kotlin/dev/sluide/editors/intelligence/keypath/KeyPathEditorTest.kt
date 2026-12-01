package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.KeyPathCrumb
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathSource
import dev.sluide.editors.intelligence.KeyPathTarget
import dev.sluide.editors.intelligence.binding.SourcePosition
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/**
 * What the key path status of an editor shows and does: the place at the caret from the fresh index, kept and stale
 * while a newer text waits for its index, nothing where no node is; a crumb jumps (recorded for Back) only while the
 * index is fresh. When the source runs is `SourceRunnerTest`'s. The indexing, the hops back to the FX thread and the
 * delays are run by hand on the test thread.
 */
class KeyPathEditorTest {
    private val file = Path.of("/p/a.json")
    private val editor = FakeCodeEditor(file, "ab\ncd\nef")

    private val tasks = ArrayDeque<Runnable>()
    private val dispatched = ArrayDeque<Runnable>()
    private val delays = mutableListOf<() -> Unit>()

    /** What the status item was told to show, in order. */
    private val shows = mutableListOf<KeyPathShown>()

    /** The jumps recorded in the history. */
    private val recorded = mutableListOf<Pair<SourcePosition, SourcePosition>>()

    /**
     * An index of a text whose nodes are its characters: the place at an offset is one crumb `<length>@<offset>`
     * jumping to the start of its line; none at the very end of the text.
     */
    private class CharacterLookup(
        private val text: String,
    ) : KeyPathLookup {
        override fun at(offset: Int): KeyPathPlace? =
            if (offset >= text.length) {
                null
            } else {
                val lineStart = text.lastIndexOf('\n', offset - 1) + 1
                KeyPathPlace(null, listOf(KeyPathCrumb("${text.length}@$offset", lineStart)), emptyList(), null)
            }

        override fun find(
            query: String,
            near: Int,
        ): KeyPathTarget = KeyPathTarget.NotFound(query)
    }

    /** Whether the source fails to index (returns `null`). */
    private var failing = false

    private val source = KeyPathSource { _, text, _ -> if (failing) null else CharacterLookup(text) }

    private fun keyPaths() =
        KeyPathEditor(
            editor,
            "JSON",
            source,
            tasks::addLast,
            dispatched::addLast,
            { _: Duration, action: () -> Unit ->
                delays += action
                AutoCloseable { delays -= action }
            },
            { from, to -> recorded += from to to },
        ) { shows += it }

    /** Runs the indexing started and everything dispatched to the FX thread. */
    private fun settle() {
        while (tasks.isNotEmpty() || dispatched.isNotEmpty()) {
            tasks.removeFirstOrNull()?.run()
            dispatched.removeFirstOrNull()?.run()
        }
    }

    private fun endDelay() {
        val action = delays.single()
        delays.clear()
        action()
    }

    private fun labels(shown: KeyPathShown) = shown.place?.crumbs?.map { it.label }

    @Test
    fun `the first index shows the place at the caret, and each caret move the place at the new caret`() {
        editor.caret = 1
        val keyPaths = keyPaths()
        assertEquals(emptyList(), shows, "nothing before the index")
        settle()
        assertEquals(listOf("8@1"), labels(keyPaths.shown))

        editor.caret = 4
        settle()

        assertEquals(listOf(listOf("8@1"), listOf("8@4")), shows.map(::labels))
        assertFalse(keyPaths.shown.stale)
    }

    @Test
    fun `a change keeps the last place stale, unmoved by the caret until the next index shows the caret's place`() {
        editor.caret = 1
        val keyPaths = keyPaths()
        settle()

        editor.edit(0, 0, "x")
        assertEquals(listOf("8@1"), labels(keyPaths.shown))
        assertTrue(keyPaths.shown.stale)
        editor.caret = 5
        settle()
        assertEquals(listOf("8@1"), labels(keyPaths.shown), "the old index's offsets do not fit the text")
        assertTrue(keyPaths.shown.stale)

        endDelay()
        settle()
        assertEquals(listOf("9@5"), labels(keyPaths.shown))
        assertFalse(keyPaths.shown.stale)
    }

    @Test
    fun `where the index has no node nothing shows`() {
        editor.caret = 8
        val keyPaths = keyPaths()
        settle()
        assertEquals(KeyPathShown(null, false), keyPaths.shown)

        editor.caret = 2
        settle()
        editor.caret = 8
        settle()

        assertEquals(listOf(listOf("8@2"), null), shows.map(::labels))
    }

    @Test
    fun `the place at an offset is the fresh index's, none while it is stale`() {
        val keyPaths = keyPaths()
        settle()
        assertEquals(listOf("8@4"), keyPaths.placeAt(4)?.crumbs?.map { it.label })

        editor.edit(0, 0, "x")

        assertNull(keyPaths.placeAt(4))
    }

    @Test
    fun `a crumb jumps to its place, recorded from the caret for Back, only while the index is fresh`() {
        editor.caret = 7
        val keyPaths = keyPaths()
        settle()
        val crumb = KeyPathCrumb("cd", 3)

        assertTrue(keyPaths.jump(crumb))

        assertEquals(listOf(3), editor.caretMoves)
        assertEquals(listOf(SourcePosition(file, 2, 1) to SourcePosition(file, 1, 0)), recorded)

        editor.edit(0, 0, "x")
        assertFalse(keyPaths.jump(crumb))
        assertEquals(listOf(3), editor.caretMoves, "a stale offset fits no text")
        assertEquals(1, recorded.size)
    }

    @Test
    fun `the status item's menu calls the hook a feature set, and nothing without one`() {
        val keyPaths = keyPaths()
        keyPaths.statusMenu(1.0, 2.0)
        val asked = mutableListOf<Pair<Double, Double>>()

        keyPaths.onStatusMenu = { x, y -> asked += x to y }
        keyPaths.statusMenu(10.0, 20.0)

        assertEquals(listOf(10.0 to 20.0), asked)
    }

    @Test
    fun `closing stops following the caret and the text`() {
        val keyPaths = keyPaths()
        settle()
        shows.clear()

        keyPaths.close()
        editor.caret = 4
        assertEquals(0, dispatched.size, "the caret is not followed")
        editor.edit(0, 0, "x")
        settle()

        assertEquals(emptyList(), shows)
        assertEquals(0, editor.subscribed)
    }

    @Test
    fun `typing keeps the place before it stale, not the old index's place at the caret moved before the change`() {
        editor.caret = 1
        val keyPaths = keyPaths()
        settle()

        // The real editor may tell the caret's move before the change, as the fake does here.
        editor.typeAtCaret("x")
        settle()

        assertEquals(listOf("8@1"), labels(keyPaths.shown))
        assertTrue(keyPaths.shown.stale)
    }

    @Test
    fun `a caret move shown after closing shows nothing`() {
        val keyPaths = keyPaths()
        settle()
        shows.clear()

        editor.caret = 4
        keyPaths.close()
        settle()

        assertEquals(emptyList(), shows)
    }

    @Test
    fun `a text the source cannot index shows nothing, and has no place at any offset`() {
        editor.caret = 1
        val keyPaths = keyPaths()
        settle()
        failing = true

        editor.edit(0, 0, "x")
        endDelay()
        settle()

        assertEquals(KeyPathShown(null, false), keyPaths.shown)
        assertNull(keyPaths.placeAt(1))
    }
}
