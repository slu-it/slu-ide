package dev.sluide.editors.preview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HeadingOutlineTest {
    @Test
    fun `depth is the rank among the levels in use`() {
        assertEquals(
            listOf(0, 1, 0),
            HeadingOutline.depths(listOf(Heading(2, "a", 0), Heading(4, "b", 1), Heading(2, "c", 2))),
        )
        assertEquals(
            listOf(0, 1, 2),
            HeadingOutline.depths(listOf(Heading(1, "a", 0), Heading(2, "b", 1), Heading(3, "c", 2))),
        )
    }

    @Test
    fun `section at a line`() {
        val result = listOf(Heading(1, "a", 1), Heading(2, "b", 3))
        assertNull(HeadingOutline.sectionAt(result, 0))
        assertEquals(0, HeadingOutline.sectionAt(result, 1))
        assertEquals(0, HeadingOutline.sectionAt(result, 2))
        assertEquals(1, HeadingOutline.sectionAt(result, 3))
        assertEquals(1, HeadingOutline.sectionAt(result, 99))
    }

    @Test
    fun `an empty document has no section and no depths`() {
        assertNull(HeadingOutline.sectionAt(emptyList(), 0))
        assertEquals(emptyList(), HeadingOutline.depths(emptyList()))
    }
}
