package dev.sluide.testruns.process

import kotlin.test.Test
import kotlin.test.assertEquals

internal class OutputLinesTest {
    private val lines = mutableListOf<String>()

    private fun split(
        vararg parts: String,
        maxLine: Int = MAX_LINE_CHARS,
    ): List<String> {
        val splitter = LineSplitter(maxLine) { lines += it }
        for (part in parts) splitter.feed(part.toCharArray() + "junk".toCharArray(), part.length)
        splitter.end()
        return lines
    }

    @Test
    fun `output is cut at line breaks, a line may span parts, and the last line needs no break`() {
        assertEquals(listOf("one", "two", "", "three"), split("one\ntw", "o\n\nthr", "ee"))
    }

    @Test
    fun `carriage returns before a line break are dropped, also in another part`() {
        assertEquals(listOf("one", "two", "three"), split("one\r\n", "two\r", "\nthree\r\r\n"))
    }

    @Test
    fun `output ending with a line break has no empty last line`() {
        assertEquals(listOf("one"), split("one\n"))
    }

    @Test
    fun `a line over the limit is cut into lines of the limit`() {
        assertEquals(listOf("abc", "def", "g", "h"), split("abcdefg\nh", maxLine = 3))
    }

    @Test
    fun `a line of exactly the limit stays one line`() {
        assertEquals(listOf("abc", "d"), split("abc\nd", maxLine = 3))
    }

    @Test
    fun `a carriage return without a line break starts the line over, as in a terminal`() {
        // cargo's progress bar: frames padded to the terminal's width, each starting over the line, then the message.
        val progress = "    Building [=>   ] 1/5: x" + " ".repeat(20) + "\r    Building [==> ] 4/5: x" + " ".repeat(20)

        assertEquals(
            listOf("    Finished `test` profile", "b"),
            split(progress, "\r    Finished `test` profile\r\n", "a\r", "b\r"),
        )
    }

    @Test
    fun `a backspace moves back one character, and what follows overwrites`() {
        // The terminal's echo of the end of file Thoreau types, on macOS (ECHO is on for a new terminal there).
        assertEquals(
            listOf("out", "in", "acd", "y"),
            split("^D\b\bout\n", "\b\bin\n", "abc\b\bcd\n", "1/5\rx\by\n"),
        )
    }

    @Test
    fun `colour around a result is dropped, also terminfo's reset of the character set`() {
        // As libtest prints into a terminal, whatever CARGO_TERM_COLOR says.
        assertEquals(
            "test fails_here ... FAILED",
            withoutEscapes("test fails_here ... \u001B[31mFAILED\u001B(B\u001B[m"),
        )
        assertEquals("test a::b ... ok", withoutEscapes("test a::b ... \u001B[32mok\u001B[0m"))
        assertEquals("   Compiling x", withoutEscapes("\u001B[1m\u001B[92m   Compiling\u001B[0m x"))
    }

    @Test
    fun `cursor moves and erasing are dropped`() {
        assertEquals("test b ... ok", withoutEscapes("\u001B[2K\u001B[1Gtest b ... \u001B[?25lok\u001B[?25h"))
    }

    @Test
    fun `window titles and links are dropped, ended by a bell or a string terminator`() {
        assertEquals("running 2 tests", withoutEscapes("\u001B]0;cargo test\u0007running 2 tests"))
        assertEquals(
            "at src/lib.rs:12:5",
            withoutEscapes("at \u001B]8;;file:///p/src/lib.rs\u001B\\src/lib.rs\u001B]8;;\u001B\\:12:5"),
        )
    }

    @Test
    fun `megabytes of text and unended sequences, as one text of a report may hold, are filtered too`() {
        val long = "x".repeat(3_000_000)

        assertEquals("a\n$long", withoutEscapes("a\n\u001B]0;$long\u0007$long"))
        assertEquals("\u001B]$long", withoutEscapes("\u001B]$long"))
        assertEquals("\u001B[" + "1".repeat(3_000_000), withoutEscapes("\u001B[" + "1".repeat(3_000_000)))
    }
}
