package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.markupediting.EditingKeyCombos
import dev.sluide.editors.markupediting.EditingTarget
import dev.sluide.editors.markupediting.FakeTarget
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.KeyCombination
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class AsciidocKeyBindingsTest {
    private val log = mutableListOf<String>()

    private fun bindings(
        target: EditingTarget,
        parts: AsciidocEditingParts = AsciidocEditingParts(),
        windows: Boolean = false,
    ) = asciidocKeyBindings(AsciidocActions(target, parts, { null }, { null }), parts, windows)

    /** Runs the action bound to [key] on [marked] and gives the text it leaves, without the selection marks. */
    private fun press(
        marked: String,
        key: KeyCodeCombination,
        parts: AsciidocEditingParts = AsciidocEditingParts(),
    ): String? {
        val target = FakeTarget(marked)
        val handled = bindings(target, parts).single { it.first == key }.second()
        assertEquals(target.change != null, handled)
        return target.result?.filter { it !in "⟨⟩‸" }
    }

    @Test
    fun `each key runs its action`() {
        assertEquals("a _w_", press("a ⟨w⟩", AsciidocKeys.ITALIC))
        assertEquals("a *w*", press("a ⟨w⟩", AsciidocKeys.BOLD))
        assertEquals("[.line-through]#w#", press("⟨w⟩", AsciidocKeys.STRIKETHROUGH))
        assertEquals("`w`", press("⟨w⟩", AsciidocKeys.MONOSPACE))
        assertEquals("link:[w]", press("⟨w⟩", AsciidocKeys.LINK))
        assertEquals("* [ ] a", press("* ‸a", AsciidocKeys.TOGGLE_CHECKLIST))
        assertEquals("h", press("== ‸h", AsciidocKeys.section(0)))
    }

    @Test
    fun `the keys are the shared combinations`() {
        assertEquals(EditingKeyCombos.BOLD, AsciidocKeys.BOLD)
        assertEquals(EditingKeyCombos.ITALIC, AsciidocKeys.ITALIC)
        assertEquals(EditingKeyCombos.STRIKETHROUGH, AsciidocKeys.STRIKETHROUGH)
        assertEquals(EditingKeyCombos.CODE, AsciidocKeys.MONOSPACE)
        assertEquals(EditingKeyCombos.LINK, AsciidocKeys.LINK)
        assertEquals(EditingKeyCombos.TOGGLE_TASK, AsciidocKeys.TOGGLE_CHECKLIST)
        assertEquals(EditingKeyCombos.heading(3), AsciidocKeys.section(3))
    }

    @ParameterizedTest(name = "level {0}")
    @ValueSource(ints = [1, 2, 3, 4, 5])
    fun `each section key sets its level, one more equals sign than the digit`(level: Int) {
        assertEquals("=".repeat(level + 1) + " h", press("‸h", AsciidocKeys.section(level)))
    }

    @Test
    fun `Shortcut+Alt+6 is bound to nothing and the document title has no key`() {
        val keys = bindings(FakeTarget("‸x")).map { it.first }
        assertFalse(EditingKeyCombos.heading(6) in keys)
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `Enter, Tab and Shift+Tab are bound only while a hook is set, either one`() {
        val none = bindings(FakeTarget("‸x")).map { it.first }
        listOf(AsciidocKeys.ENTER, AsciidocKeys.TAB, AsciidocKeys.SHIFT_TAB).forEach { assertFalse(it in none) }

        listOf(
            AsciidocEditingParts(tableKeys = FakeHook(log, "t")),
            AsciidocEditingParts(listKeys = FakeHook(log, "l")),
        ).forEach { parts ->
            val keys = bindings(FakeTarget("‸x"), parts).map { it.first }
            listOf(AsciidocKeys.ENTER, AsciidocKeys.TAB, AsciidocKeys.SHIFT_TAB).forEach { assertTrue(it in keys) }
        }
    }

    @Test
    fun `Enter, Tab and Shift+Tab run the hooks`() {
        val parts = AsciidocEditingParts(listKeys = FakeHook(log, "l", "L"))
        assertEquals("Lx", press("x‸", AsciidocKeys.ENTER, parts))
        assertEquals("Lx", press("x‸", AsciidocKeys.TAB, parts))
        assertEquals("Lx", press("x‸", AsciidocKeys.SHIFT_TAB, parts))
        assertEquals(listOf("l.enter", "l.tab(outdent=false)", "l.tab(outdent=true)"), log)
    }

    @Test
    fun `a key whose hooks answer null is not handled`() {
        val parts = AsciidocEditingParts(tableKeys = FakeHook(log, "t", change = null))
        val target = FakeTarget("x‸")
        assertFalse(bindings(target, parts).single { it.first == AsciidocKeys.ENTER }.second())
        assertNull(target.change)
    }

    @Test
    fun `no key is handled while the editor is not editable`() {
        val target = FakeTarget("⟨w⟩", editable = false)
        val parts = AsciidocEditingParts(tableKeys = FakeHook(log, "t"))
        bindings(target, parts).forEach { (key, action) -> assertFalse(action(), key.displayText) }
        assertNull(target.change)
    }

    @Test
    fun `Shift+Tab has Shift and Enter and Tab have not`() {
        assertEquals(KeyCombination.ModifierValue.DOWN, AsciidocKeys.SHIFT_TAB.shift)
        assertEquals(KeyCombination.ModifierValue.UP, AsciidocKeys.TAB.shift)
        assertEquals(KeyCombination.ModifierValue.UP, AsciidocKeys.ENTER.shift)
        assertEquals(KeyCombination.ModifierValue.UP, AsciidocKeys.ENTER.shortcut)
    }

    @Test
    fun `all keys are bound off Windows`() {
        assertEquals(12, bindings(FakeTarget("‸x")).size)
        assertEquals(15, bindings(FakeTarget("‸x"), AsciidocEditingParts(listKeys = FakeHook(log, "l"))).size)
        assertTrue(bindings(FakeTarget("‸x")).any { it.first == AsciidocKeys.LINK })
    }

    @Test
    fun `Windows leaves the Shortcut+Alt keys unbound because AltGr is Ctrl+Alt there`() {
        val parts = AsciidocEditingParts(listKeys = FakeHook(log, "l"))
        val keys = bindings(FakeTarget("‸x"), parts, windows = true).map { it.first }
        assertEquals(
            listOf(
                AsciidocKeys.BOLD,
                AsciidocKeys.ITALIC,
                AsciidocKeys.STRIKETHROUGH,
                AsciidocKeys.MONOSPACE,
                AsciidocKeys.ENTER,
                AsciidocKeys.TAB,
                AsciidocKeys.SHIFT_TAB,
            ),
            keys,
        )
    }
}
