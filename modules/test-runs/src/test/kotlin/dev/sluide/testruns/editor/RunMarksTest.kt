package dev.sluide.testruns.editor

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class RunMarksTest {
    private val marks = RunMarks<String>()

    @Test
    fun `listeners hear of changed marks with the marks before, not of an equal map`() {
        val heard = mutableListOf<Map<Int, String>>()
        assertEquals(emptyMap(), marks.marks)
        marks.onChanged { heard += it }

        marks.marks = mapOf(1 to "a")
        marks.marks = HashMap(mapOf(1 to "a"))
        marks.marks = emptyMap()

        assertEquals(listOf(emptyMap(), mapOf(1 to "a")), heard)
    }

    @Test
    fun `a listener whose handle is closed hears nothing more`() {
        var heard = 0
        marks.onChanged { heard += 10 }
        marks.onChanged { heard++ }.close()

        marks.marks = mapOf(1 to "a")

        assertEquals(10, heard)
    }

    @Test
    fun `a listener may close itself while being told, the others still hear`() {
        val heard = mutableListOf<String>()
        lateinit var once: AutoCloseable
        once =
            marks.onChanged {
                heard += "once"
                once.close()
            }
        marks.onChanged { heard += "kept" }

        marks.marks = mapOf(1 to "a")
        marks.marks = emptyMap()

        assertEquals(listOf("once", "kept", "kept"), heard)
    }
}
