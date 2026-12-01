package dev.sluide.editors.intelligence.sourcesymbols

import dev.sluide.editors.intelligence.FakeCodeEditor
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The Shortcut+hover link over a fake symbol source: asked once per place, answered from the last answer while it
 * covers the mouse's offset, one question at a time, and asked again after a change of the text. The source's thread
 * and the way back are queues run by hand.
 */
class SymbolLinksTest {
    private val editor = FakeCodeEditor(Path.of("/p/a.yml"), "a: &x 1\nb: *x\n")
    private val tasks = ArrayDeque<Runnable>()
    private val dispatched = ArrayDeque<Runnable>()
    private val source = FakeSymbolSource()
    private val symbols = SymbolEditor(editor, source, tasks::addLast, dispatched::addLast) { _, _ -> }
    private var changes = 0
    private val links = SymbolLinks(symbols) { changes++ }

    private fun settle() {
        while (tasks.isNotEmpty() || dispatched.isNotEmpty()) {
            tasks.removeFirstOrNull()?.run()
            dispatched.removeFirstOrNull()?.run()
        }
    }

    private fun askedOffsets() = source.asked.map { it.offset }

    @Test
    fun `a name with a definition is linked once the source answered, then from that answer`() {
        assertNull(links.linkAt(12), "not before the source answered")
        settle()
        assertEquals(1, changes)

        assertEquals(12 until 13, links.linkAt(12))
        assertEquals(12 until 13, links.linkAt(12))
        assertEquals(listOf(12), askedOffsets(), "answered from the last answer")
    }

    @Test
    fun `a place without a symbol or without a definition is not linked and not asked again`() {
        source.answer = { if (it == 12) FakeSymbolSource.ALIAS.copy(definition = null) else null }
        links.linkAt(12)
        settle()
        assertNull(links.linkAt(12))

        links.linkAt(9)
        settle()
        assertNull(links.linkAt(9))
        assertEquals(listOf(12, 9), askedOffsets())
        assertEquals(2, changes)
    }

    @Test
    fun `one question at a time, then the place the mouse is at now`() {
        links.linkAt(12)
        links.linkAt(4)
        assertEquals(1, tasks.size)
        settle()
        assertNull(links.linkAt(4))
        settle()

        assertEquals(4 until 5, links.linkAt(4))
        assertEquals(listOf(12, 4), askedOffsets())
    }

    @Test
    fun `a change of the text drops the answer and the question on its way, so the place is asked again`() {
        links.linkAt(12)
        settle()
        editor.edit(14, 14, "")
        assertNull(links.linkAt(12))
        editor.edit(14, 14, "")
        settle()
        assertNull(links.linkAt(12), "asked again: the one on its way was dropped")
        settle()

        assertEquals(12 until 13, links.linkAt(12))
        assertEquals(listOf(12, 12, 12), askedOffsets())
    }

    @Test
    fun `closing drops the question on its way`() {
        links.linkAt(12)
        links.close()
        settle()

        assertEquals(0, changes)
    }
}
