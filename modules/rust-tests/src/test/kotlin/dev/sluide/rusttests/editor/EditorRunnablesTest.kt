package dev.sluide.rusttests.editor

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** An editor's runnables hand their play marks to its [dev.sluide.testruns.editor.RunMarks] (ADR 0217). */
class EditorRunnablesTest {
    @Test
    fun `an answer's play marks become the editor's marks, none once nothing is served`() {
        val lib = assertNotNull(runnablesOf(runnablesAnswer("runnables-files", 254)))
        val runnables = EditorRunnables()

        runnables.show(lib)
        assertEquals(lib, runnables.runnables)
        assertEquals(playMarks(lib), runnables.marks.marks)
        runnables.show(emptyList())

        assertEquals(emptyMap(), runnables.marks.marks)
    }
}
