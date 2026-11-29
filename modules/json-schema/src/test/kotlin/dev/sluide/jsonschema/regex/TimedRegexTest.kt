package dev.sluide.jsonschema.regex

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.regex.Pattern

/** A regex search with a time budget and a cancel: its four endings and the cadence of its checks. */
class TimedRegexTest {
    private val roomy = 60_000_000_000L

    private fun find(
        pattern: String,
        input: String,
        budgetNanos: Long = roomy,
        cancelled: () -> Boolean = { false },
    ) = TimedRegex.find(Pattern.compile(pattern), input, budgetNanos, cancelled)

    @Test
    fun `a pattern is found anywhere in the text`() {
        assertEquals(MatchOutcome.MATCH, find("b+", "aabbaa"))
        assertEquals(MatchOutcome.NO_MATCH, find("^b+", "aabbaa"))
    }

    @Test
    fun `without a cancel a long match runs to its end`() {
        val input = "a".repeat(10_000) + "b"

        assertEquals(MatchOutcome.NO_MATCH, TimedRegex.find(Pattern.compile("^a*$"), input, roomy))
    }

    @Test
    fun `a pattern that takes minutes ends as timed out`() {
        assertEquals(MatchOutcome.TIMED_OUT, find("^(.*a){25}$", "a".repeat(40) + "b", budgetNanos = 50_000_000L))
    }

    @Test
    fun `a cancel ends a long match as cancelled`() {
        assertEquals(MatchOutcome.CANCELLED, find("^a*$", "a".repeat(10_000) + "b", cancelled = { true }))
    }

    @Test
    fun `the clock and the cancel are read only every 4096 characters, so a short match is never cut`() {
        assertEquals(MatchOutcome.NO_MATCH, find("^a*$", "aaab", budgetNanos = 0, cancelled = { true }))
        assertEquals(MatchOutcome.TIMED_OUT, find("^a*$", "a".repeat(10_000) + "b", budgetNanos = 0))
    }

    @Test
    fun `the cancel is asked once per 4096 reads`() {
        val asked = AtomicInteger()
        find("^a*$", "a".repeat(20_000) + "b") { asked.incrementAndGet() > 1_000_000 }

        // 20,001 reads by the scanner at the least: more than four asks, far fewer than one per read
        assertEquals(true, asked.get() in 4..20_000, "asked ${asked.get()} times")
    }

    @Test
    fun `a long match inside its budget gives the real answer`() {
        assertEquals(MatchOutcome.NO_MATCH, find("^a*$", "a".repeat(20_000) + "b"))
        assertEquals(MatchOutcome.MATCH, find("^a*$", "a".repeat(20_000)))
    }

    @Test
    fun `the text a match sees has the text's length, characters and parts`() {
        val text = TimedRegex.Deadline("abcdef", System.nanoTime() + roomy)

        assertEquals(6, text.length)
        assertEquals('c', text[2])
        assertEquals("bcd", text.subSequence(1, 4).toString())
        assertEquals("abcdef", text.toString())
        assertEquals(3, text.subSequence(1, 4).length)
    }

    @Test
    fun `a part of the text runs against the same deadline`() {
        val part = TimedRegex.Deadline("a".repeat(10_000), System.nanoTime() - 1).subSequence(0, 9_000)

        val stop = assertThrows(TimedRegex.Stop::class.java) { for (index in 0 until part.length) part[index] }

        assertEquals(false, stop.byCancel)
    }

    @Test
    fun `a part of the text asks the same cancel`() {
        val part = TimedRegex.Deadline("a".repeat(10_000), System.nanoTime() + roomy) { true }.subSequence(0, 9_000)

        val stop = assertThrows(TimedRegex.Stop::class.java) { for (index in 0 until part.length) part[index] }

        assertEquals(true, stop.byCancel)
    }

    @Test
    fun `a cancel wins over a deadline that has passed too`() {
        val text = TimedRegex.Deadline("a".repeat(10_000), System.nanoTime() - 1) { true }

        val stop = assertThrows(TimedRegex.Stop::class.java) { for (index in 0 until text.length) text[index] }

        assertEquals(true, stop.byCancel)
    }
}
