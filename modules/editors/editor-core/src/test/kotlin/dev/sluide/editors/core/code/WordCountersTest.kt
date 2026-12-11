package dev.sluide.editors.core.code

import dev.sluide.editors.core.WordCountResult
import dev.sluide.editors.core.WordCounter
import javafx.scene.control.IndexRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * [WordCounters], the counter of an editor's words item, and [PLAIN_WORDS], the default of plain text; that the words
 * item follows the counter is `DocumentCountsUiTest`'s.
 */
class WordCountersTest {
    private val first = WordCounter { _, _ -> WordCountResult(1, null) }
    private val second = WordCounter { _, _ -> WordCountResult(2, null) }

    @Test
    fun `the counter set last wins and closing it restores the one before, then the default`() {
        val counters = WordCounters(PLAIN_WORDS)
        assertSame(PLAIN_WORDS, counters.current.get())

        val firstHandle = counters.set(first)
        assertSame(first, counters.current.get())
        val secondHandle = counters.set(second)
        assertSame(second, counters.current.get())

        secondHandle.close()
        assertSame(first, counters.current.get())
        firstHandle.close()
        assertSame(PLAIN_WORDS, counters.current.get())
    }

    @Test
    fun `closing an earlier counter keeps the last, and closing a handle twice changes nothing`() {
        val counters = WordCounters(null)
        assertNull(counters.current.get(), "no default: no words item")

        val firstHandle = counters.set(first)
        val secondHandle = counters.set(second)
        firstHandle.close()
        assertSame(second, counters.current.get())
        val again = counters.set(first)
        firstHandle.close()
        assertSame(first, counters.current.get(), "the first handle's counter is gone already")

        again.close()
        assertSame(second, counters.current.get())
        secondHandle.close()
        assertNull(counters.current.get())
    }

    @Test
    fun `the same counter set twice stays until both handles are closed`() {
        val counters = WordCounters(null)
        val one = counters.set(first)
        val two = counters.set(first)

        one.close()
        assertSame(first, counters.current.get())
        two.close()
        assertNull(counters.current.get())
    }

    @Test
    fun `plain text counts its words and those of the selection by the shared rules`() {
        val text = "one two-three four\nfive"

        assertEquals(WordCountResult(4, null), PLAIN_WORDS.count(text, IndexRange(2, 2)))
        assertEquals(WordCountResult(4, 2), PLAIN_WORDS.count(text, IndexRange(4, 15)))
        assertEquals(WordCountResult(4, 1), PLAIN_WORDS.count(text, IndexRange(5, 6)), "a part of a word is one")
    }
}
