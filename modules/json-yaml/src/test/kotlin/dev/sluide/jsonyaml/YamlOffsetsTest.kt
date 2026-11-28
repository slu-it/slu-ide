package dev.sluide.jsonyaml

import kotlin.test.Test
import kotlin.test.assertEquals

/** Code point indices to UTF-16 offsets and offsets to lines. */
class YamlOffsetsTest {
    @Test
    fun `without supplementary characters indices are offsets, clamped to the text`() {
        val offsets = YamlOffsets("ab")
        assertEquals(1, offsets.ofCodePoint(1))
        assertEquals(2, offsets.ofCodePoint(99))
        assertEquals(0, offsets.ofCodePoint(-5))
    }

    @Test
    fun `supplementary characters count once in an index and twice in an offset`() {
        val offsets = YamlOffsets("😀a😀b")
        assertEquals(0, offsets.ofCodePoint(0))
        assertEquals(2, offsets.ofCodePoint(1))
        assertEquals(5, offsets.ofCodePoint(3))
        assertEquals(3, offsets.ofCodePoint(2))
        assertEquals(6, offsets.ofCodePoint(4))
    }

    @Test
    fun `an index beyond the text or before it is clamped also with supplementary characters`() {
        val offsets = YamlOffsets("😀a")
        assertEquals(3, offsets.ofCodePoint(99))
        assertEquals(0, offsets.ofCodePoint(-1))
    }

    @Test
    fun `lines end at LF, CRLF and a lone CR`() {
        val offsets = YamlOffsets("a\nb\r\nc\rd")
        // a0 \n1 b2 \r3 \n4 c5 \r6 d7
        assertEquals(listOf(0, 0, 1, 1, 1, 2, 2, 3), (0..7).map { offsets.line(it) })
    }

    @Test
    fun `a CR that ends the text ends a line`() {
        assertEquals(1, YamlOffsets("a\r").line(2))
    }
}
