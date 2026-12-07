package dev.sluide.editors.markdown.editing

import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class MarkdownKeyBindingsTest {
    private fun bindings(
        target: EditingTarget,
        windows: Boolean = false,
    ) = markdownKeyBindings(MarkdownActions(target) { null }, windows)

    /** Runs the action bound to [key] on [marked] and gives the text it leaves, without the selection marks. */
    private fun press(
        marked: String,
        key: KeyCodeCombination,
    ): String? {
        val target = FakeTarget(marked)
        val handled = bindings(target).single { it.first == key }.second()
        assertEquals(target.change != null, handled)
        return target.result
            ?.replace("‸", "")
            ?.replace("⟨", "")
            ?.replace("⟩", "")
    }

    @Test
    fun `each key runs its action`() {
        assertEquals("a *w*", press("a ⟨w⟩", MarkdownKeys.ITALIC))
        assertEquals("a **w**", press("a ⟨w⟩", MarkdownKeys.BOLD))
        assertEquals("~~w~~", press("⟨w⟩", MarkdownKeys.STRIKETHROUGH))
        assertEquals("`w`", press("⟨w⟩", MarkdownKeys.CODE))
        assertEquals("[w]()", press("⟨w⟩", MarkdownKeys.LINK))
        assertEquals("- [ ] a", press("- ‸a", MarkdownKeys.TOGGLE_TASK))
        assertEquals("h", press("# ‸h", MarkdownKeys.heading(0)))
        assertEquals("- a\n- b", press("- a\n  - b‸", MarkdownKeys.SHIFT_TAB))
        assertEquals("- a\n  - b", press("- a\n- b‸", MarkdownKeys.TAB))
        assertEquals("- a\n- ", press("- a‸", MarkdownKeys.ENTER))
    }

    @Test
    fun `each heading key sets its level`() {
        (1..6).forEach { level ->
            assertEquals("#".repeat(level) + " h", press("‸h", MarkdownKeys.heading(level)), "level $level")
        }
    }

    @Test
    fun `a key whose action does not apply is not handled`() {
        val target = FakeTarget("plain‸")
        assertFalse(bindings(target).single { it.first == MarkdownKeys.ENTER }.second())
        assertNull(target.change)
    }

    @Test
    fun `no key is handled while the editor is not editable`() {
        val target = FakeTarget("⟨w⟩", editable = false)
        bindings(target).forEach { (key, action) -> assertFalse(action(), key.displayText) }
        assertNull(target.change)
    }

    @Test
    fun `Shift+Tab has Shift and Enter and Tab have not`() {
        assertEquals(KeyCombination.ModifierValue.DOWN, MarkdownKeys.SHIFT_TAB.shift)
        assertEquals(KeyCombination.ModifierValue.UP, MarkdownKeys.TAB.shift)
        assertEquals(KeyCombination.ModifierValue.UP, MarkdownKeys.ENTER.shift)
        assertEquals(KeyCombination.ModifierValue.UP, MarkdownKeys.ENTER.shortcut)
    }

    @Test
    fun `all keys are bound off Windows`() {
        assertEquals(16, bindings(FakeTarget("‸x")).size)
        assertTrue(bindings(FakeTarget("‸x")).any { it.first == MarkdownKeys.LINK })
    }

    @Test
    fun `Windows leaves the Shortcut+Alt keys unbound because AltGr is Ctrl+Alt there`() {
        val keys = bindings(FakeTarget("‸x"), windows = true).map { it.first }
        assertEquals(
            listOf(
                MarkdownKeys.BOLD,
                MarkdownKeys.ITALIC,
                MarkdownKeys.STRIKETHROUGH,
                MarkdownKeys.CODE,
                MarkdownKeys.ENTER,
                MarkdownKeys.TAB,
                MarkdownKeys.SHIFT_TAB,
            ),
            keys,
        )
    }

    @Test
    fun `a key is shown only where it is bound`() {
        assertNotNull(shownKey(MarkdownKeys.LINK, windows = false))
        assertNull(shownKey(MarkdownKeys.LINK, windows = true))
        assertNull(shownKey(MarkdownKeys.heading(2), windows = true))
        assertEquals(MarkdownKeys.BOLD, shownKey(MarkdownKeys.BOLD, windows = true))
    }
}
