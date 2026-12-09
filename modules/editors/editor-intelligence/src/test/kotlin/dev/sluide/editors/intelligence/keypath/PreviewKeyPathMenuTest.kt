package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.intelligence.FakeCodeEditor
import dev.sluide.editors.intelligence.KeyPathCopy
import dev.sluide.editors.intelligence.KeyPathCrumb
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathSource
import dev.sluide.editors.intelligence.KeyPathTarget
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.value.ObservableBooleanValue
import javafx.scene.control.Menu
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/** What a right-click on a preview node offers: the dirty, stale and no-place cases, the items, what a choice copies. */
class PreviewKeyPathMenuTest {
    private class DirtyEditor : FakeCodeEditor(Path.of("/p/a.json"), "{\"a\": 1}") {
        val unsaved = SimpleBooleanProperty(false)
        override val dirty: ObservableBooleanValue get() = unsaved
    }

    /** An index with a node at every offset of the text, whose copy is `.at<offset>`. */
    private class OffsetLookup(
        private val length: Int,
    ) : KeyPathLookup {
        override fun at(offset: Int): KeyPathPlace? =
            if (offset >= length) {
                null
            } else {
                KeyPathPlace(null, listOf(KeyPathCrumb("a", offset)), listOf(KeyPathCopy("jq", ".at$offset")), null)
            }

        override fun find(
            query: String,
            near: Int,
        ): KeyPathTarget = KeyPathTarget.NotFound(query)
    }

    private val editor = DirtyEditor()
    private val copied = mutableListOf<String>()
    private val closers = mutableListOf<AutoCloseable>()
    private val menu = PreviewKeyPathMenu(editor, copied::add)

    private val place =
        KeyPathPlace(
            null,
            listOf(KeyPathCrumb("a", 4)),
            listOf(
                KeyPathCopy("jq", ".a"),
                KeyPathCopy("JSONPath", null, "not expressible"),
            ),
            null,
        )

    @AfterEach
    fun close() = closers.reversed().forEach { it.close() }

    /** Registers key paths for the editor whose index (run inline) has a node at each offset of its text. */
    private fun register(): KeyPathEditor {
        val keyPaths =
            KeyPathEditor(
                editor,
                "JSON",
                KeyPathSource { _, text, _ -> OffsetLookup(text.length) },
                { it.run() },
                { it.run() },
                { _: Duration, _: () -> Unit -> AutoCloseable {} },
                { _, _ -> },
            ) {}
        closers += keyPaths
        closers += KeyPathEditors.register(editor, keyPaths)
        return keyPaths
    }

    private fun submenu(
        offset: Int,
        current: Boolean = true,
    ): List<String> =
        menu.items(offset, current).map { item ->
            (item as Menu).let {
                it.text + ": " +
                    it.items.map { entry -> entry.text }
            }
        }

    @Test
    fun `an editor without key paths gives no items`() {
        assertEquals(emptyList(), menu.items(0, true))
    }

    @Test
    fun `a clean editor with a fresh index gives the copies of the node at the offset`() {
        register()

        assertEquals(listOf("Copy JSON Path: [jq   .at3]"), submenu(3))
    }

    @Test
    fun `choosing a copy of the items copies its text`() {
        register()

        (menu.items(5, true).single() as Menu).items.single().fire()

        assertEquals(listOf(".at5"), copied)
    }

    @Test
    fun `an offset without a node gives no items`() {
        register()

        assertEquals(emptyList(), submenu(99))
    }

    @Test
    fun `a page that is not current gets the note, though the index is fresh and the editor clean`() {
        register()

        assertEquals(listOf("Copy JSON Path: [$NOT_CURRENT]"), submenu(3, current = false))
        assertTrue((menu.items(3, false).single() as Menu).items.single().isDisable)
    }

    @Test
    fun `a dirty editor whose page is current gets the copies`() {
        register()
        editor.unsaved.set(true)

        assertEquals(listOf("Copy JSON Path: [jq   .at3]"), submenu(3, current = true))
    }

    @Test
    fun `a change waiting for its index gets the checking note`() {
        register()
        editor.edit(0, 0, " ")

        assertEquals(listOf("Copy JSON Path: [(checking…)]"), submenu(3))
        assertTrue((menu.items(3, true).single() as Menu).items.single().isDisable)
    }

    @Test
    fun `choosing a copy puts its text on the clipboard, a disabled one has none to choose`() {
        val items = assertNotNull(previewSubmenu("JSON", true, true, place, copied::add)).items

        assertFalse(items[0].isDisable)
        assertTrue(items[1].isDisable)
        items[0].fire()
        items[1].fire()
        assertEquals(listOf(".a"), copied)
    }

    private companion object {
        const val NOT_CURRENT = "(the preview does not show the current text)"
    }
}
