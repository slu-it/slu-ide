package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.EditingTarget
import dev.sluide.editors.markupediting.FakeTarget
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.applied
import dev.sluide.editors.markupediting.parseMarked
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class MarkdownActionsTest {
    private class FakeTableKeys(
        private val change: TextChange? = TextChange(listOf(OffsetEdit(0, 0, "T")), IndexRange(1, 1)),
    ) : TableKeys {
        val asked = mutableListOf<String>()

        override fun enter(
            text: String,
            selection: IndexRange,
        ) = change.also { asked += "enter" }

        override fun tab(
            text: String,
            selection: IndexRange,
        ) = change.also { asked += "tab" }

        override fun shiftTab(
            text: String,
            selection: IndexRange,
        ) = change.also { asked += "shiftTab" }
    }

    private fun actions(
        target: EditingTarget,
        tableKeys: TableKeys? = null,
        clipboard: String? = null,
    ) = MarkdownActions(target, tableKeys) { clipboard }

    @ParameterizedTest
    @EnumSource(InlineStyle::class)
    fun `an inline style applies what toggleInline gives`(style: InlineStyle) {
        val target = FakeTarget("a ⟨word⟩ b")
        assertTrue(actions(target).inline(style))
        val (text, selection) = parseMarked("a ⟨word⟩ b")
        assertEquals(applied(text, toggleInline(text, selection, style)), target.result)
    }

    @Test
    fun `a heading level applies what setHeading gives`() {
        val target = FakeTarget("one\n‸two")
        assertTrue(actions(target).heading(3))
        assertEquals("one\n### ‸two", target.result)
    }

    @ParameterizedTest
    @EnumSource(BlockStyle::class)
    fun `a block style applies what toggleBlock gives`(style: BlockStyle) {
        val target = FakeTarget("⟨one\ntwo⟩")
        assertTrue(actions(target).block(style))
        val (text, selection) = parseMarked("⟨one\ntwo⟩")
        assertEquals(applied(text, toggleBlock(text, selection, style)), target.result)
    }

    @Test
    fun `toggle task applies what toggleTask gives`() {
        val target = FakeTarget("- ‸a")
        assertTrue(actions(target).toggleTask())
        val (text, selection) = parseMarked("- ‸a")
        assertEquals(applied(text, toggleTask(text, selection)), target.result)
        assertEquals("- [ ] a", target.result!!.replace("‸", ""))
    }

    @Test
    fun `a code block and a rule apply their changes`() {
        val code = FakeTarget("‸")
        assertTrue(actions(code).codeBlock())
        assertEquals("```\n‸\n```", code.result)
        val rule = FakeTarget("x\n‸")
        assertTrue(actions(rule).rule())
        assertTrue(rule.result!!.contains("---"))
    }

    @Test
    fun `a link takes the URL on the clipboard`() {
        val target = FakeTarget("⟨text⟩")
        assertTrue(actions(target, clipboard = " https://example.org/a \n").link())
        assertEquals("[text](https://example.org/a)‸", target.result)
    }

    @Test
    fun `a link leaves the destination empty when the clipboard holds no URL`() {
        val plain = FakeTarget("⟨text⟩")
        assertTrue(actions(plain, clipboard = "just words").link())
        assertEquals("[text](‸)", plain.result)
        val none = FakeTarget("⟨text⟩")
        assertTrue(actions(none, clipboard = null).link())
        assertEquals("[text](‸)", none.result)
    }

    @Test
    fun `no action applies while the target is not editable`() {
        val clipboard = "https://example.org"
        val calls: List<(MarkdownActions) -> Boolean> =
            listOf(
                { it.inline(InlineStyle.BOLD) },
                { it.heading(1) },
                { it.block(BlockStyle.BULLET) },
                { it.toggleTask() },
                { it.link() },
                { it.codeBlock() },
                { it.rule() },
                { it.enter() },
                { it.tab(false) },
                { it.tab(true) },
                { it.pasteUrl() },
            )
        calls.forEachIndexed { index, call ->
            val target = FakeTarget("⟨- a⟩", editable = false)
            assertFalse(call(actions(target, FakeTableKeys(), clipboard)), "action $index")
            assertNull(target.change, "action $index")
        }
    }

    @Test
    fun `an action is not handled when the editor refuses the change`() {
        assertFalse(actions(FakeTarget("⟨a⟩", accepts = false)).inline(InlineStyle.BOLD))
    }

    @Test
    fun `enter continues a list item`() {
        val target = FakeTarget("- a‸")
        assertTrue(actions(target).enter())
        assertEquals("- a\n- ‸", target.result)
    }

    @Test
    fun `enter is not handled outside a list or with a selection`() {
        val plain = FakeTarget("just text‸")
        assertFalse(actions(plain).enter())
        assertNull(plain.change)
        val selected = FakeTarget("- a⟨bc⟩")
        assertFalse(actions(selected).enter())
        assertNull(selected.change)
    }

    @Test
    fun `the table keys come before the lists`() {
        val keys = FakeTableKeys()
        val target = FakeTarget("- a‸")
        assertTrue(actions(target, keys).enter())
        assertEquals("T- a", target.result?.replace("‸", ""))
        assertEquals(listOf("enter"), keys.asked)
    }

    @Test
    fun `the table keys are asked with a selection too`() {
        val keys = FakeTableKeys()
        assertTrue(actions(FakeTarget("- ⟨a⟩"), keys).enter())
        assertEquals(listOf("enter"), keys.asked)
    }

    @Test
    fun `a table key that does not apply leaves it to the lists`() {
        val keys = FakeTableKeys(change = null)
        val target = FakeTarget("- a‸")
        assertTrue(actions(target, keys).enter())
        assertEquals("- a\n- ‸", target.result)
        assertEquals(listOf("enter"), keys.asked)
    }

    @Test
    fun `tab and shift tab ask the table keys by their own function`() {
        val keys = FakeTableKeys()
        assertTrue(actions(FakeTarget("‸"), keys).tab(outdent = false))
        assertTrue(actions(FakeTarget("‸"), keys).tab(outdent = true))
        assertEquals(listOf("tab", "shiftTab"), keys.asked)
    }

    @Test
    fun `tab indents a list item by the editor's indent style and shift tab outdents it`() {
        val indent = FakeTarget("- a\n- b‸")
        assertTrue(actions(indent).tab(outdent = false))
        assertEquals("- a\n  - b‸", indent.result)
        val outdent = FakeTarget("- a\n  - b‸")
        assertTrue(actions(outdent).tab(outdent = true))
        assertEquals("- a\n- b‸", outdent.result)
    }

    @Test
    fun `tab is not handled outside a list`() {
        val target = FakeTarget("plain‸")
        assertFalse(actions(target).tab(outdent = false))
        assertFalse(actions(target).tab(outdent = true))
        assertNull(target.change)
    }

    @Test
    fun `a URL pasted over a selection becomes a link`() {
        val target = FakeTarget("see ⟨docs⟩ here")
        assertTrue(actions(target, clipboard = "  https://example.org/x\n").pasteUrl())
        assertEquals("see [docs](https://example.org/x)‸ here", target.result)
    }

    @Test
    fun `a paste is left to the editor without a selection, a URL or text`() {
        val caret = FakeTarget("see ‸ here")
        assertFalse(actions(caret, clipboard = "https://example.org").pasteUrl())
        val words = FakeTarget("see ⟨docs⟩ here")
        assertFalse(actions(words, clipboard = "not a url").pasteUrl())
        val empty = FakeTarget("see ⟨docs⟩ here")
        assertFalse(actions(empty, clipboard = null).pasteUrl())
        assertNull(caret.change ?: words.change ?: empty.change)
    }

    @Test
    fun `a URL pasted over a selected URL is left to the editor`() {
        val target = FakeTarget("see ⟨https://old.example⟩ here")
        assertFalse(actions(target, clipboard = "https://new.example").pasteUrl())
        assertNull(target.change)
    }
}
