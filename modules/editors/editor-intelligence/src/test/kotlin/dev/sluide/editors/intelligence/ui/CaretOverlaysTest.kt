package dev.sluide.editors.intelligence.ui

import dev.sluide.editors.intelligence.FakeCodeEditor
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals

/** The registry of overlays that replace each other: who hides when, per editor, and entries gone with their handle. */
class CaretOverlaysTest {
    private val editor = FakeCodeEditor(Path.of("a.json"), "x")
    private val other = FakeCodeEditor(Path.of("b.json"), "y")
    private val hidden = mutableListOf<String>()

    private fun overlay(
        name: String,
        on: FakeCodeEditor = editor,
    ) = CaretOverlays.register(on) { hidden += name }

    @Test
    fun `showing one overlay hides the others of the editor but not itself`() {
        val a = overlay("a")
        val b = overlay("b")
        val c = overlay("c")

        b.shown()

        assertEquals(listOf("a", "c"), hidden)
        listOf(a, b, c).forEach { it.close() }
    }

    @Test
    fun `an overlay of another editor stays`() {
        val a = overlay("a")
        val b = overlay("b", other)

        a.shown()

        assertEquals(emptyList(), hidden)
        a.close()
        b.close()
    }

    @Test
    fun `a closed overlay is not hidden and its editor has none left`() {
        val a = overlay("a")
        val b = overlay("b")
        a.close()

        b.shown()
        assertEquals(emptyList(), hidden)

        b.close()
        val c = overlay("c")
        c.shown()
        assertEquals(emptyList(), hidden)
        c.close()
    }

    @Test
    fun `closing twice is harmless and leaves the others registered`() {
        val a = overlay("a")
        val b = overlay("b")
        val c = overlay("c")
        b.close()
        b.close()

        c.shown()
        assertEquals(listOf("a"), hidden)
        a.close()
        c.close()
    }

    @Test
    fun `the last closed overlay of an editor leaves nothing behind, and a closed one closes or shows harmlessly`() {
        val before = CaretOverlays.editorCount
        val a = overlay("a")
        val b = overlay("b", other)
        assertEquals(before + 2, CaretOverlays.editorCount)

        a.close()
        b.close()
        assertEquals(before, CaretOverlays.editorCount, "no strong reference to either editor stays")

        a.close()
        a.shown()
        assertEquals(emptyList(), hidden)
        assertEquals(false, a.othersShowing(), "an editor without overlays has none showing")
    }

    @Test
    fun `others showing counts the shown overlays of the same editor but not the asking one`() {
        var aShows = false
        var bShows = false
        val a = CaretOverlays.register(editor, { aShows }) {}
        val b = CaretOverlays.register(editor, { bShows }) {}
        val elsewhere = CaretOverlays.register(other, { true }) {}

        assertEquals(false, a.othersShowing(), "none shows")
        aShows = true
        assertEquals(false, a.othersShowing(), "itself does not count")
        assertEquals(true, b.othersShowing())
        aShows = false
        bShows = true
        assertEquals(true, a.othersShowing())
        listOf(a, b, elsewhere).forEach { it.close() }
    }
}
