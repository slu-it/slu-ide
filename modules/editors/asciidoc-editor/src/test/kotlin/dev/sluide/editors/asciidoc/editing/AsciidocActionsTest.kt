package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.asciidoc.editing.tables.AsciidocTableKeys
import dev.sluide.editors.markupediting.EditingTarget
import dev.sluide.editors.markupediting.FakeTarget
import dev.sluide.editors.markupediting.applied
import dev.sluide.editors.markupediting.parseMarked
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class AsciidocActionsTest {
    private fun actions(
        target: EditingTarget,
        parts: AsciidocEditingParts = AsciidocEditingParts(),
        clipboard: String? = null,
        language: String? = null,
    ) = AsciidocActions(target, parts, { clipboard }, { language })

    @ParameterizedTest
    @EnumSource(InlineStyle::class)
    fun `an inline style applies what toggleInline gives`(style: InlineStyle) {
        val target = FakeTarget("a ⟨word⟩ b")
        assertTrue(actions(target).inline(style))
        val (text, selection) = parseMarked("a ⟨word⟩ b")
        assertEquals(applied(text, toggleInline(text, selection, style)), target.result)
    }

    @Test
    fun `a section level is one more equals sign than its number, the title one, a paragraph none`() {
        val level = FakeTarget("one\n‸two")
        assertTrue(actions(level).sectionLevel(3))
        assertEquals("one\n==== ‸two", level.result)

        val title = FakeTarget("one\n‸two")
        assertTrue(actions(title).documentTitle())
        assertEquals("one\n= ‸two", title.result)

        val paragraph = FakeTarget("== ‸two")
        assertTrue(actions(paragraph).sectionLevel(0))
        assertEquals("‸two", paragraph.result)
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
    fun `toggle checklist, quote, code block, rule, sidebar and example apply theirs`() {
        val checklist = FakeTarget("* ‸a")
        assertTrue(actions(checklist).toggleChecklist())
        assertEquals("* [ ] ‸a", checklist.result)

        val quote = FakeTarget("⟨a⟩")
        assertTrue(actions(quote).quote())
        assertEquals("____\n⟨a⟩\n____", quote.result)

        val code = FakeTarget("⟨a⟩")
        assertTrue(actions(code).codeBlock())
        assertEquals("----\n⟨a⟩\n----", code.result)

        val rule = FakeTarget("a‸")
        assertTrue(actions(rule).rule())
        assertEquals("a\n\n'''‸", rule.result)

        val sidebar = FakeTarget("⟨a⟩")
        assertTrue(actions(sidebar).sidebar())
        assertEquals("****\n⟨a⟩\n****", sidebar.result)

        val example = FakeTarget("⟨a⟩")
        assertTrue(actions(example).example())
        assertEquals("====\n⟨a⟩\n====", example.result)
    }

    @ParameterizedTest
    @EnumSource(Admonition::class)
    fun `an admonition applies what insertAdmonition gives`(kind: Admonition) {
        val target = FakeTarget("⟨a⟩")
        assertTrue(actions(target).admonition(kind))
        assertEquals("[${kind.name}]\n====\n⟨a⟩\n====", target.result)
    }

    @Test
    fun `a source block asks for the language, an empty answer gives a plain source block`() {
        val kotlin = FakeTarget("⟨a⟩")
        assertTrue(actions(kotlin, language = "kotlin").sourceBlock())
        assertEquals("[source,kotlin]\n----\n⟨a⟩\n----", kotlin.result)

        val none = FakeTarget("⟨a⟩")
        assertTrue(actions(none, language = "").sourceBlock())
        assertEquals("[source]\n----\n⟨a⟩\n----", none.result)
    }

    @Test
    fun `a source block is not handled when the editor refuses it`() {
        val target = FakeTarget("⟨a⟩", accepts = false)
        assertFalse(actions(target, language = "kotlin").sourceBlock())
    }

    @Test
    fun `cancelling the language question inserts nothing`() {
        val target = FakeTarget("⟨a⟩")
        assertFalse(actions(target, language = null).sourceBlock())
        assertNull(target.change)
    }

    @Test
    fun `a link takes the url on the clipboard, trimmed, or else is a link macro`() {
        val withUrl = FakeTarget("⟨text⟩")
        assertTrue(actions(withUrl, clipboard = " https://x.org\n").link())
        assertEquals("https://x.org[text]‸", withUrl.result)

        val other = FakeTarget("⟨text⟩")
        assertTrue(actions(other, clipboard = "not a url").link())
        assertEquals("link:‸[text]", other.result)

        val empty = FakeTarget("⟨text⟩")
        assertTrue(actions(empty, clipboard = null).link())
        assertEquals("link:‸[text]", empty.result)
    }

    @Test
    fun `a paste of a url over a selection becomes a link`() {
        val target = FakeTarget("a ⟨text⟩ b")
        assertTrue(actions(target, clipboard = "https://x.org").pasteUrl())
        assertEquals("a https://x.org[text]‸ b", target.result)
    }

    @Test
    fun `a paste is left to the editor without a selection, over a url or without a url on the clipboard`() {
        listOf(
            "a ‸ b" to "https://x.org",
            "a ⟨https://y.org⟩ b" to "https://x.org",
            "a ⟨text⟩ b" to "text",
            "a ⟨text⟩ b" to null,
        ).forEach { (marked, clipboard) ->
            val target = FakeTarget(marked)
            assertFalse(actions(target, clipboard = clipboard).pasteUrl(), "$marked, $clipboard")
            assertNull(target.change, "$marked, $clipboard")
        }
    }

    @Test
    fun `no action does anything while the target is not editable, and none asks`() {
        var asked = 0
        val target = FakeTarget("⟨a⟩", editable = false)
        val actions =
            AsciidocActions(target, AsciidocEditingParts(FakeHook(mutableListOf(), "T")), { "https://x.org" }) {
                asked++
                "kotlin"
            }
        val all =
            InlineStyle.entries.map { { actions.inline(it) } } + BlockStyle.entries.map { { actions.block(it) } } +
                Admonition.entries.map { { actions.admonition(it) } } +
                listOf(
                    { actions.sectionLevel(2) },
                    actions::documentTitle,
                    actions::toggleChecklist,
                    actions::quote,
                    actions::link,
                    actions::codeBlock,
                    actions::sourceBlock,
                    actions::sidebar,
                    actions::example,
                    actions::rule,
                    actions::enter,
                    { actions.tab(false) },
                    actions::pasteUrl,
                )
        all.forEach { assertFalse(it()) }
        assertNull(target.change)
        assertEquals(0, asked)
    }

    @Test
    fun `an action is not handled when the editor refuses the change`() {
        val target = FakeTarget("⟨a⟩", accepts = false)
        assertFalse(actions(target).inline(InlineStyle.BOLD))
        assertEquals("*⟨a⟩*", target.result)
    }

    @Test
    fun `Enter asks the table hook first, then the list hook, and applies the first answer`() {
        val log = mutableListOf<String>()
        val target = FakeTarget("x‸")
        val parts = AsciidocEditingParts(FakeHook(log, "table", change = null), FakeHook(log, "list", "L"))
        assertTrue(actions(target, parts).enter())
        assertEquals(listOf("table.enter", "list.enter"), log)
        assertEquals("L‸x", target.result)
    }

    @Test
    fun `the table hook's answer for Enter is applied without asking the list hook`() {
        val log = mutableListOf<String>()
        val target = FakeTarget("x‸")
        val parts = AsciidocEditingParts(FakeHook(log, "table", "T"), FakeHook(log, "list", "L"))
        assertTrue(actions(target, parts).enter())
        assertEquals(listOf("table.enter"), log)
        assertEquals("T‸x", target.result)
    }

    @Test
    fun `Enter after a list item in an a cell continues the list, with the real table and list hooks`() {
        val target = FakeTarget("[cols=\"1a\"]\n|===\n|\n* one‸\n* two\n|===\n")
        val parts = AsciidocEditingParts(AsciidocTableKeys, AsciidocListKeys)
        assertTrue(actions(target, parts).enter())
        assertEquals("[cols=\"1a\"]\n|===\n|\n* one\n* ‸\n* two\n|===\n", target.result)
    }

    @Test
    fun `Tab and Shift+Tab ask the hooks in order with the direction`() {
        val log = mutableListOf<String>()
        val parts = AsciidocEditingParts(FakeHook(log, "table", change = null), FakeHook(log, "list", "L"))
        val tab = FakeTarget("x‸")
        assertTrue(actions(tab, parts).tab(outdent = false))
        assertEquals("L‸x", tab.result)
        val back = FakeTarget("x‸")
        assertTrue(actions(back, parts).tab(outdent = true))
        assertEquals(
            listOf(
                "table.tab(outdent=false)",
                "list.tab(outdent=false)",
                "table.tab(outdent=true)",
                "list.tab(outdent=true)",
            ),
            log,
        )
    }

    @Test
    fun `the table hook's answer for Tab is applied without asking the list hook`() {
        val log = mutableListOf<String>()
        val parts = AsciidocEditingParts(FakeHook(log, "table", "T"), FakeHook(log, "list", "L"))
        val target = FakeTarget("x‸")
        assertTrue(actions(target, parts).tab(outdent = false))
        assertEquals(listOf("table.tab(outdent=false)"), log)
        assertEquals("T‸x", target.result)
    }

    @Test
    fun `a key whose hooks all answer null is not handled, so the editor takes it`() {
        val log = mutableListOf<String>()
        val parts = AsciidocEditingParts(FakeHook(log, "table", change = null), FakeHook(log, "list", change = null))
        val target = FakeTarget("x‸")
        assertFalse(actions(target, parts).enter())
        assertFalse(actions(target, parts).tab(outdent = false))
        assertNull(target.change)
        assertFalse(actions(target).enter())
        assertFalse(actions(target).tab(outdent = true))
    }
}
