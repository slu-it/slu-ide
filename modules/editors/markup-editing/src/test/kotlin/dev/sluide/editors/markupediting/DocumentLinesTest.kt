package dev.sluide.editors.markupediting

import dev.sluide.editors.core.OffsetEdit
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

internal class DocumentLinesTest {
    private fun bounds(text: String) = splitLines(text).map { it.start to it.end }

    @Test
    fun `lines split at line breaks and the end has an empty line`() {
        assertEquals(listOf(0 to 1, 2 to 3, 4 to 4), bounds("a\nb\n"))
        assertEquals(listOf(0 to 0), bounds(""))
        assertEquals(listOf(0 to 0, 1 to 1), bounds("\n"))
    }

    @ParameterizedTest(name = "offset {0} is in line {1}")
    @CsvSource("0,0", "1,0", "2,1", "3,1", "4,2")
    fun `an offset at a line break belongs to the line it ends`(
        offset: Int,
        line: Int,
    ) {
        assertEquals(line, lineIndexAt(splitLines("a\nb\n"), offset))
    }

    @ParameterizedTest(name = "[{0}, {1}) touches {2}..{3}")
    @CsvSource("0,0,0,0", "0,1,0,0", "0,2,0,0", "0,3,0,1", "1,3,0,1", "2,3,1,1", "2,2,1,1", "0,5,0,2", "0,4,0,1")
    fun `a selection ending at a line start does not touch that line`(
        start: Int,
        end: Int,
        first: Int,
        last: Int,
    ) {
        assertEquals(first..last, touchedLines(splitLines("a\nb\ncd"), IndexRange(start, end)))
    }

    @Test
    fun `mapOffset moves an offset behind an edit and keeps one before it`() {
        val edits = listOf(OffsetEdit(2, 5, "xy"))
        assertEquals(1, mapOffset(1, edits, true))
        assertEquals(2, mapOffset(2, edits, true))
        assertEquals(4, mapOffset(5, edits, false))
        assertEquals(5, mapOffset(6, edits, false))
    }

    @Test
    fun `mapOffset puts an offset inside a replacement at its end`() {
        assertEquals(4, mapOffset(3, listOf(OffsetEdit(2, 5, "xy")), false))
        assertEquals(2, mapOffset(3, listOf(OffsetEdit(2, 5, "")), false))
        assertEquals(7, mapOffset(4, listOf(OffsetEdit(0, 0, "ab"), OffsetEdit(2, 6, "xyz")), false))
    }

    @Test
    fun `mapOffset puts an offset at an insertion behind it only when asked`() {
        val edits = listOf(OffsetEdit(3, 3, "ab"))
        assertEquals(5, mapOffset(3, edits, true))
        assertEquals(3, mapOffset(3, edits, false))
        assertEquals(2, mapOffset(2, edits, true))
        assertEquals(6, mapOffset(4, edits, false))
        val after = listOf(OffsetEdit(0, 0, "ab"), OffsetEdit(3, 3, "x"))
        assertEquals(6, mapOffset(3, after, true), "behind the insertion, the edits before it counted")
        assertEquals(5, mapOffset(3, after, false))
    }

    @Test
    fun `mapOffset adds up the edits before the offset`() {
        val edits = listOf(OffsetEdit(0, 0, "ab"), OffsetEdit(2, 3, ""), OffsetEdit(5, 5, "xyz"))
        assertEquals(14, mapOffset(10, edits, true))
        assertEquals(5, mapOffset(4, edits, true))
    }

    @Test
    fun `lineEdits keeps the common end of a line before the common start`() {
        val text = "xx\naa\nabc"
        val lines = splitLines(text)
        assertEquals(listOf(OffsetEdit(3, 3, "a")), lineEdits(text, lines, mapOf(1 to "aaa")))
        assertEquals(listOf(OffsetEdit(7, 8, "X")), lineEdits(text, lines, mapOf(2 to "aXc")))
        assertEquals(listOf(OffsetEdit(6, 9, "")), lineEdits(text, lines, mapOf(2 to "")))
        assertEquals(listOf(OffsetEdit(0, 0, "ab")), lineEdits(text, lines, mapOf(0 to "abxx")))
        assertEquals(listOf(OffsetEdit(2, 2, "y")), lineEdits(text, lines, mapOf(0 to "xxy")))
    }

    @Test
    fun `lineEdits skips lines that stay and orders by line`() {
        val text = "a\nb\nc"
        val lines = splitLines(text)
        assertEquals(emptyList(), lineEdits(text, lines, mapOf(0 to "a", 1 to "b")))
        assertEquals(
            listOf(OffsetEdit(0, 1, "x"), OffsetEdit(4, 5, "z")),
            lineEdits(text, lines, mapOf(2 to "z", 1 to "b", 0 to "x")),
        )
    }

    @Test
    fun `lineChange maps both ends of the selection behind insertions`() {
        val change = lineChange(IndexRange(0, 3), listOf(OffsetEdit(0, 0, "# ")))
        assertEquals(IndexRange(2, 5), change.selection)
        assertEquals(IndexRange(3, 5), lineChange(IndexRange(1, 3), listOf(OffsetEdit(0, 0, "# "))).selection)
    }

    @ParameterizedTest(name = "[{0}, {1}) of \"a|  |b|c\" (| a line break): {2}")
    @CsvSource("2,2,'1'", "0,6,'0,2'", "0,8,'0,2,3'", "2,5,'1'", "1,3,'0'")
    fun `a block action changes the touched lines without the blank ones, or the one line touched`(
        start: Int,
        end: Int,
        lines: String,
    ) {
        val text = "a\n  \nb\nc"
        assertEquals(lines.split(',').map(String::toInt), targetLines(text, splitLines(text), IndexRange(start, end)))
    }

    @Test
    fun `columns count a tab as the tab width`() {
        assertEquals(5, columns("\t ", 4))
        assertEquals(9, columns("\t ", 8))
        assertEquals(0, columns("", 4))
    }
}
