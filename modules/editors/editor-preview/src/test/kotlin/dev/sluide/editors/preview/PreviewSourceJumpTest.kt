package dev.sluide.editors.preview

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PreviewSourceJumpTest {
    private val text = "# Title\n\nSome words here\n"

    @Test
    fun `the page's answer gives the offset and the line, each when it has one`() {
        val both = assertNotNull(parsePageSourcePoint("""{"o": 12, "line": 2}"""))
        assertEquals(12, both.offset)
        assertEquals(2, both.line)

        val lineOnly = assertNotNull(parsePageSourcePoint("""{"o": null, "line": 2}"""))
        assertNull(lineOnly.offset)
        assertEquals(2, lineOnly.line)

        val offsetOnly = assertNotNull(parsePageSourcePoint("""{"o": 0}"""))
        assertEquals(0, offsetOnly.offset)
        assertNull(offsetOnly.line)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "null", "not json", "[1]", "{}", """{"o": "x", "line": -1}""", """{"o": -3}"""])
    fun `an answer without a usable offset or line is none`(answer: String) {
        assertNull(parsePageSourcePoint(answer))
    }

    @Test
    fun `an answer that is no string is none`() {
        assertNull(parsePageSourcePoint(null))
        assertNull(parsePageSourcePoint(5))
    }

    @Test
    fun `a clean source jumps to the character's offset`() {
        assertEquals(17, sourceOffsetFor(PageSourcePoint(17, 2), dirty = false, text))
    }

    @Test
    fun `a dirty source jumps to the start of the block's line, the offsets being the saved text's`() {
        assertEquals(9, sourceOffsetFor(PageSourcePoint(17, 2), dirty = true, text))
    }

    @Test
    fun `a point outside any run jumps to the start of its line`() {
        assertEquals(9, sourceOffsetFor(PageSourcePoint(null, 2), dirty = false, text))
        assertEquals(0, sourceOffsetFor(PageSourcePoint(null, 0), dirty = false, text))
        // A text that starts with a line break: line 1 starts after it.
        assertEquals(1, sourceOffsetFor(PageSourcePoint(null, 1), dirty = false, "\nabc"))
    }

    @Test
    fun `an offset or line past the text is clamped to it`() {
        assertEquals(text.length, sourceOffsetFor(PageSourcePoint(500, null), dirty = false, text))
        // The last line is the empty one after the final line break.
        assertEquals(text.length, sourceOffsetFor(PageSourcePoint(null, 40), dirty = false, text))
        assertEquals(0, sourceOffsetFor(PageSourcePoint(null, 40), dirty = false, ""))
    }

    @Test
    fun `a page that knows neither offset nor line gives no jump`() {
        assertNull(sourceOffsetFor(PageSourcePoint(null, null), dirty = false, text))
        assertNull(sourceOffsetFor(PageSourcePoint(5, null), dirty = true, text))
    }

    @Test
    fun `an offset is a line and a column`() {
        assertEquals(0 to 0, positionOf(text, 0))
        assertEquals(0 to 7, positionOf(text, 7))
        assertEquals(1 to 0, positionOf(text, 8))
        assertEquals(2 to 5, positionOf(text, 14))
        assertEquals(3 to 0, positionOf(text, text.length))
    }

    @Test
    fun `an offset outside the text is kept within it`() {
        assertEquals(3 to 0, positionOf(text, 500))
        assertEquals(0 to 0, positionOf(text, -4))
    }
}
