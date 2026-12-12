package dev.sluide.cargo.session

import kotlin.test.Test
import kotlin.test.assertEquals

class StderrExcerptTest {
    @Test
    fun `a short stderr is kept whole, without the blank ends`() {
        assertEquals("error: x\n  | y", StderrExcerpt.of("\n\nerror: x\n  | y\n\n"))
    }

    @Test
    fun `only the last 20 lines are kept`() {
        val stderr = (1..25).joinToString("\n") { "line $it" }

        assertEquals((6..25).joinToString("\n") { "line $it" }, StderrExcerpt.of(stderr))
    }

    @Test
    fun `at most 2000 characters are kept, the last ones`() {
        val stderr = "first\n" + "a".repeat(1_990) + "\n" + "z".repeat(1_995)

        val excerpt = StderrExcerpt.of(stderr)

        assertEquals(2_000, excerpt.length)
        assertEquals("z".repeat(1_995), excerpt.takeLast(1_995))
    }

    @Test
    fun `control characters are stripped but newlines and tabs stay`() {
        assertEquals("error: red\n\tat x", StderrExcerpt.of("error: red\u0000\r\n\tat\u0007 x\u007f"))
    }

    @Test
    fun `colour sequences leave no fragments`() {
        assertEquals("error: red bold", StderrExcerpt.of("\u001b[31;1merror:\u001b[0m red \u001b[1mbold\u001b[0m"))
    }

    @Test
    fun `colour sequences with private parameter bytes and hyperlinks leave no fragments`() {
        assertEquals("a b", StderrExcerpt.of("a\u001b[<1;2m \u001b[>4;1mb"))
        assertEquals("see docs here", StderrExcerpt.of("see \u001b]8;;https://x.test/\u0007docs\u001b]8;;\u0007 here"))
        assertEquals("see docs", StderrExcerpt.of("see \u001b]8;;https://x.test/\u001b\\docs\u001b]8;;\u001b\\"))
    }

    @Test
    fun `bidirectional controls are stripped`() {
        val bidi = "\u202a\u202b\u202c\u202d\u202e\u2066\u2067\u2068\u2069"

        assertEquals("error: file.rs", StderrExcerpt.of("error: ${bidi}file.rs$bidi"))
        assertEquals("a\u2065b\u202fc\u206ad", StderrExcerpt.of("a\u2065b\u202fc\u206ad"))
    }

    @Test
    fun `a surrogate pair is never split by the character cap`() {
        val pair = "\uD83D\uDE00"
        val stderr = "x" + pair.repeat(1_000) + "y"

        val excerpt = StderrExcerpt.of(stderr)

        assertEquals(pair.repeat(999) + "y", excerpt)
        assertEquals(1_999, excerpt.length)
    }

    @Test
    fun `empty stderr is empty`() {
        assertEquals("", StderrExcerpt.of(" \n\t\n"))
    }
}
