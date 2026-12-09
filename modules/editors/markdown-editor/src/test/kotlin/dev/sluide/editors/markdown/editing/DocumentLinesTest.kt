package dev.sluide.editors.markdown.editing

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class DocumentLinesTest {
    @Test
    fun `a line with quote, list marker and task is split into its parts`() {
        val p = parseLine("  > > - [x]  text")
        assertEquals("  ", p.indent)
        assertEquals("> > ", p.quote)
        assertEquals("", p.inner)
        assertEquals("-", p.listMarker)
        assertEquals(" ", p.gap)
        assertEquals("[x]", p.task)
        assertEquals("  ", p.taskGap)
        assertEquals(6, p.markerStart)
        assertEquals(13, p.contentStart)
        assertEquals(6, p.levelStart)
        assertEquals("", p.levelWhitespace)
        assertTrue(p.isItem)
        assertTrue(p.isBullet)
        assertTrue(p.isChecked)
        assertNull(p.number)
        assertNull(p.delimiter)
    }

    @Test
    fun `a numbered item has its number and delimiter`() {
        val p = parseLine("12) a")
        assertEquals(12, p.number)
        assertEquals(')', p.delimiter)
        assertTrue(p.isItem)
        assertFalse(p.isBullet)
        assertFalse(p.isChecked)
        assertEquals(0, p.levelStart)
        assertEquals("", p.levelWhitespace)
        assertEquals(4, p.contentStart)
        assertEquals(2, p.digits)
        assertEquals(3, p.markerWidth)
    }

    @Test
    fun `leading zeros count as digits of the marker`() {
        val p = parseLine("007. a")
        assertEquals(7, p.number)
        assertEquals(3, p.digits)
        assertEquals('.', p.delimiter)
        assertEquals(4, p.markerWidth)
    }

    @Test
    fun `a bullet has no number`() {
        val p = parseLine("* a")
        assertNull(p.number)
        assertNull(p.delimiter)
        assertEquals(0, p.digits)
        assertEquals(1, p.markerWidth)
    }

    @Test
    fun `the list marker starts behind indent, quote and the whitespace after it`() {
        assertEquals(3, parseLine(">  - a").markerStart)
        assertEquals(4, parseLine(" >  - a").markerStart)
    }

    @Test
    fun `whitespace before a plain line is its level`() {
        val p = parseLine("  text")
        assertEquals("  ", p.levelWhitespace)
        assertEquals(0, p.levelStart)
        assertEquals(2, p.contentStart)
        assertFalse(p.isItem)
        assertNull(p.listMarker)
        assertNull(p.number)
        assertNull(p.delimiter)
        assertEquals(0, p.digits)
        assertEquals(0, p.markerWidth)
        assertEquals("", p.gap)
        assertNull(p.task)
        assertEquals("", p.taskGap)
    }

    @Test
    fun `whitespace behind a quote marker is the level of the line`() {
        val p = parseLine("> \t x")
        assertEquals("> ", p.quote)
        assertEquals("\t ", p.inner)
        assertEquals("\t ", p.levelWhitespace)
        assertEquals(2, p.levelStart)
    }

    @Test
    fun `an unchecked task is not checked and X counts as checked`() {
        assertFalse(parseLine("- [ ] a").isChecked)
        assertTrue(parseLine("- [X] a").isChecked)
    }

    @ParameterizedTest(name = "{0} is no list item")
    @CsvSource("---", "- - -", "* * *", "___", "-a", "1.5", "1a", "--", "+x", "1234567890. a", "[ ] a")
    fun `rules and marker lookalikes are no items`(line: String) {
        assertFalse(parseLine(line).isItem)
    }

    @ParameterizedTest(name = "{0} is a list item")
    @CsvSource("-", "- a", "* a", "+ a", "1. a", "9) a", "123456789. a")
    fun `markers followed by a space or the line end are items`(line: String) {
        assertTrue(parseLine(line).isItem)
    }

    @Test
    fun `a task needs a space or the line end behind its box`() {
        assertEquals("[ ]", parseLine("- [ ]").task)
        assertNull(parseLine("- [ ]x").task)
        assertNull(parseLine("- [y] a").task)
        assertNull(parseLine("[ ] a").task)
    }
}
