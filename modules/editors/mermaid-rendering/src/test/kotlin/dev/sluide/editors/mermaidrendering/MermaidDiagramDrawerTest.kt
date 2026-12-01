package dev.sluide.editors.mermaidrendering

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MermaidDiagramDrawerTest {
    private val first = DrawnDiagram("<svg/>", "<svg/>", null)

    @Test
    fun `what came in is kept and what is missing failed`() {
        val drawings = drawnDiagrams(3, listOf(first), "Timed out")

        assertSame(first, drawings[0])
        assertFalse(drawings[0].failed)
        for (missing in drawings.drop(1)) {
            assertEquals("Timed out", missing.error)
            assertTrue(missing.failed)
            assertNull(missing.light)
            assertNull(missing.dark)
        }
    }

    @Test
    fun `a diagram that is missing without a failure was not drawn`() {
        val missing = drawnDiagrams(2, listOf(first), null)[1]

        assertEquals("Not drawn", missing.error)
        assertTrue(missing.failed)
    }

    @Test
    fun `everything came in`() {
        assertEquals(listOf(first), drawnDiagrams(1, listOf(first), null))
        assertEquals(emptyList(), drawnDiagrams(0, emptyList(), "Timed out"))
    }

    @Test
    fun `the driver's message becomes a drawing`() {
        val drawn = assertNotNull(drawnDiagram("""{"light":"<svg>l</svg>","dark":"<svg>d</svg>","error":null}"""))

        assertEquals("<svg>l</svg>", drawn.light)
        assertEquals("<svg>d</svg>", drawn.dark)
        assertNull(drawn.error)
        assertFalse(drawn.failed)
    }

    @Test
    fun `Mermaid's error becomes the drawing's error, a field that is no string is none`() {
        val drawn = assertNotNull(drawnDiagram("""{"light":null,"dark":5,"error":"Parse error"}"""))

        assertNull(drawn.light)
        assertNull(drawn.dark)
        assertEquals("Parse error", drawn.error)
    }

    @Test
    fun `a message that is no JSON is no drawing`() {
        assertNull(drawnDiagram("{not json"))
    }

    @Test
    fun `nothing to draw returns at once, without an engine`() {
        // No FX toolkit runs in this unit test: starting an engine would fail.
        assertEquals(emptyList(), WebViewDiagramDrawer().draw(emptyList()))
    }
}
