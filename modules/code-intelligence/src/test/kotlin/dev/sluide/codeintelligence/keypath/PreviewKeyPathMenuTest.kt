package dev.sluide.codeintelligence.keypath

import dev.sluide.codeintelligence.FakeCodeEditor
import dev.sluide.codeintelligence.KeyPathCopy
import dev.sluide.codeintelligence.KeyPathCrumb
import dev.sluide.codeintelligence.KeyPathPlace
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a right-click on a preview node offers: the line's offset, the dirty, stale and no-place cases, the items. */
class PreviewKeyPathMenuTest {
    private val editor = FakeCodeEditor(Path.of("/p/a.json"), "{\n  \"a\": 1,\n\t\"b\": 2,\n   \n}")
    private val copied = mutableListOf<String>()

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

    @Test
    fun `the offset of a line is its first character that is not a blank`() {
        assertEquals(0, firstNonBlankOffset(editor, 0))
        assertEquals(4, firstNonBlankOffset(editor, 1))
        assertEquals(13, firstNonBlankOffset(editor, 2), "a tab counts as a blank")
    }

    @Test
    fun `the offset of a blank line is its end`() {
        // Line 3 is three spaces, starting at offset 21.
        assertEquals(24, firstNonBlankOffset(editor, 3))
    }

    @Test
    fun `a line the editor does not have has no offset`() {
        assertNull(firstNonBlankOffset(editor, 5))
        assertNull(firstNonBlankOffset(editor, -1))
    }

    @Test
    fun `an unsaved editor gets one disabled note, whatever the index says`() {
        val menu = assertNotNull(previewSubmenu("JSON", dirty = true, fresh = true, place = place, copied::add))

        assertEquals("Copy JSON Path", menu.text)
        assertEquals(listOf("(save first: the preview shows the saved file)"), menu.items.map { it.text })
        assertTrue(menu.items.single().isDisable)
    }

    @Test
    fun `a stale index gets one disabled checking note`() {
        val menu = assertNotNull(previewSubmenu("YAML", dirty = false, fresh = false, place = null, copied::add))

        assertEquals("Copy YAML Path", menu.text)
        assertEquals(listOf("(checking…)"), menu.items.map { it.text })
        assertTrue(menu.items.single().isDisable)
    }

    @Test
    fun `a fresh index without a place gives no submenu`() {
        assertNull(previewSubmenu("JSON", dirty = false, fresh = true, place = null, copied::add))
    }

    @Test
    fun `a fresh index with a place gives its copies`() {
        val menu = assertNotNull(previewSubmenu("JSON", dirty = false, fresh = true, place = place, copied::add))

        assertEquals("Copy JSON Path", menu.text)
        assertEquals(listOf("jq   .a", "JSONPath (not expressible)"), menu.items.map { it.text })
    }

    @Test
    fun `choosing a copy puts its text on the clipboard, a disabled one has none to choose`() {
        val items = keyPathCopyItems(place.copies, copied::add)

        assertFalse(items[0].isDisable)
        assertTrue(items[1].isDisable)
        items[0].fire()
        assertEquals(listOf(".a"), copied)
    }

    @Test
    fun `a copy with a text and a reason, or with neither, is disabled and copies nothing`() {
        val items =
            keyPathCopyItems(
                listOf(KeyPathCopy("jq", ".a", "too long"), KeyPathCopy("yq", null)),
                copied::add,
            )

        assertEquals(listOf("jq   .a (too long)", "yq"), items.map { it.text })
        assertTrue(items.all { it.isDisable })
        items.forEach { it.fire() }
        assertEquals(emptyList(), copied)
    }
}
