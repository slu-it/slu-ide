package dev.sluide.rusttests.editor

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** An editor's runnables tell their listeners only of changed play marks (ADR 0217). */
class EditorRunnablesTest {
    @Test
    fun `listeners hear of changed marks with the marks before, not of the same answer again`() {
        val lib = assertNotNull(runnablesOf(runnablesAnswer("runnables-files", 254)))
        val runnables = EditorRunnables()
        val heard = mutableListOf<Set<Int>>()
        runnables.onMarksChanged { before -> heard += before.keys }

        runnables.show(lib)
        runnables.show(assertNotNull(runnablesOf(runnablesAnswer("runnables-files", 254))))
        runnables.show(emptyList())

        assertEquals(listOf(emptySet(), playMarks(lib).keys), heard)
    }

    @Test
    fun `a listener whose handle is closed hears nothing more`() {
        val runnables = EditorRunnables()
        var heard = 0
        val kept = runnables.onMarksChanged { heard += 10 }
        runnables.onMarksChanged { heard++ }.close()

        runnables.show(assertNotNull(runnablesOf(runnablesAnswer("runnables-files", 254))))

        assertEquals(10, heard)
        kept.close()
    }
}
