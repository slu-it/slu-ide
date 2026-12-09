package dev.sluide.editors.markdown.editing

import dev.sluide.editors.markupediting.case
import dev.sluide.editors.markupediting.checkChange
import dev.sluide.editors.markupediting.parseMarked
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals

internal class BlockStylesTest {
    @ParameterizedTest(name = "{0} -> {1} (level {2})")
    @MethodSource("headings")
    fun `setHeading replaces or removes the marker`(
        input: String,
        expected: String,
        level: Int,
    ) = checkChange(input, expected) { text, selection -> setHeading(text, selection, level) }

    @Test
    fun `setHeading names the refused level`() {
        val error = assertThrows<IllegalArgumentException> { setHeading("a", parseMarked("‸a").selection, 7) }
        assertEquals("Heading level out of range: 7", error.message)
    }

    @Test
    fun `setHeading refuses a negative level`() {
        assertThrows<IllegalArgumentException> { setHeading("a", parseMarked("‸a").selection, -1) }
    }

    @ParameterizedTest(name = "{1}: {0} -> {2}")
    @MethodSource("blocks")
    fun `toggleBlock applies or removes a style`(
        input: String,
        style: BlockStyle,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> toggleBlock(text, selection, style) }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("tasks")
    fun `toggleTask checks, unchecks or converts`(
        input: String,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> toggleTask(text, selection) }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("codeBlocks")
    fun `insertCodeBlock fences the selection on its own lines`(
        input: String,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> insertCodeBlock(text, selection) }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("rules")
    fun `insertRule puts a blank line before the rule`(
        input: String,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> insertRule(text, selection) }

    companion object {
        @JvmStatic
        fun headings(): Stream<Arguments> =
            Stream.of(
                Arguments.of("‸foo", "# ‸foo", 1),
                Arguments.of("fo‸o", "## fo‸o", 2),
                Arguments.of("# fo‸o", "## fo‸o", 2),
                Arguments.of("### fo‸o", "# fo‸o", 1),
                Arguments.of("## foo‸", "foo‸", 0),
                Arguments.of("## foo‸", "foo‸", 2),
                Arguments.of("foo‸", "foo‸", 0),
                Arguments.of("‸", "# ‸", 1),
                Arguments.of("# ‸", "‸", 1),
                Arguments.of("⟨a\n\nb⟩", "# ⟨a\n\n# b⟩", 1),
                Arguments.of("⟨# a\n## b⟩", "⟨# a\n# b⟩", 1),
                Arguments.of("⟨# a\n# b⟩", "⟨a\nb⟩", 1),
                Arguments.of("⟨# a\nb⟩", "⟨# a\n# b⟩", 1),
                Arguments.of("#tag‸", "# #tag‸", 1),
                Arguments.of("  foo‸", "  # foo‸", 1),
                Arguments.of("###### x‸", "x‸", 6),
                Arguments.of("x‸", "###### x‸", 6),
                Arguments.of("####### x‸", "# ####### x‸", 1),
                Arguments.of("#‸", "## ‸", 2),
                Arguments.of("# a #‸", "## a #‸", 2),
                Arguments.of("a\n⟨b\n⟩c", "a\n# ⟨b\n⟩c", 1),
                Arguments.of("- a‸", "- # a‸", 1),
                Arguments.of("> Note‸", "> # Note‸", 1),
                Arguments.of("> # T‸", "> T‸", 0),
                Arguments.of("> # T‸", "> ## T‸", 2),
                Arguments.of("> > a‸", "> > # a‸", 1),
                Arguments.of("- [ ] a‸", "- [ ] # a‸", 1),
                Arguments.of("1. # a‸", "1. a‸", 1),
                Arguments.of("# 日本‸", "## 日本‸", 2),
                Arguments.of("\tfoo‸", "\t# foo‸", 1),
            )

        @JvmStatic
        fun blocks(): Stream<Arguments> =
            Stream.of(
                // bullets
                Arguments.of("fo‸o", BlockStyle.BULLET, "- fo‸o"),
                Arguments.of("- fo‸o", BlockStyle.BULLET, "fo‸o"),
                Arguments.of("* fo‸o", BlockStyle.BULLET, "fo‸o"),
                Arguments.of("⟨a\nb⟩", BlockStyle.BULLET, "- ⟨a\n- b⟩"),
                Arguments.of("⟨a\n\nb⟩", BlockStyle.BULLET, "- ⟨a\n\n- b⟩"),
                Arguments.of("⟨- a\nb⟩", BlockStyle.BULLET, "⟨- a\n- b⟩"),
                Arguments.of("⟨1. a\n2. b⟩", BlockStyle.BULLET, "⟨- a\n- b⟩"),
                Arguments.of("⟨- [ ] a\n- b⟩", BlockStyle.BULLET, "⟨- a\n- b⟩"),
                Arguments.of("  ⟨a⟩", BlockStyle.BULLET, "  - ⟨a⟩"),
                Arguments.of("⟨  - a\n  - b⟩", BlockStyle.BULLET, "⟨  a\n  b⟩"),
                Arguments.of("‸", BlockStyle.BULLET, "- ‸"),
                Arguments.of("⟨a\n⟩b", BlockStyle.BULLET, "- ⟨a\n⟩b"),
                Arguments.of("⟨\n\n⟩", BlockStyle.BULLET, "⟨\n\n⟩"),
                Arguments.of("⟨\n⟩", BlockStyle.BULLET, "- ⟨\n⟩"),
                Arguments.of("日本‸", BlockStyle.BULLET, "- 日本‸"),
                // numbered
                Arguments.of("⟨a\nb\nc⟩", BlockStyle.NUMBERED, "1. ⟨a\n2. b\n3. c⟩"),
                Arguments.of("⟨a\n\nb⟩", BlockStyle.NUMBERED, "1. ⟨a\n\n2. b⟩"),
                Arguments.of("⟨1. a\n2. b⟩", BlockStyle.NUMBERED, "⟨a\nb⟩"),
                Arguments.of("⟨1. a\nb⟩", BlockStyle.NUMBERED, "⟨1. a\n2. b⟩"),
                Arguments.of("⟨2. a\nb⟩", BlockStyle.NUMBERED, "⟨1. a\n2. b⟩"),
                Arguments.of("⟨- a\n- b⟩", BlockStyle.NUMBERED, "⟨1. a\n2. b⟩"),
                Arguments.of("⟨- [x] a\n- [ ] b⟩", BlockStyle.NUMBERED, "⟨1. a\n2. b⟩"),
                Arguments.of("⟨10) a\n11) b⟩", BlockStyle.NUMBERED, "⟨a\nb⟩"),
                Arguments.of("⟨1. [ ] a⟩", BlockStyle.NUMBERED, "⟨1. a⟩"),
                // tasks
                Arguments.of("a‸", BlockStyle.TASK, "- [ ] a‸"),
                Arguments.of("⟨- a\n1. b⟩", BlockStyle.TASK, "⟨- [ ] a\n- [ ] b⟩"),
                Arguments.of("⟨- [ ] a\n- [x] b⟩", BlockStyle.TASK, "⟨a\nb⟩"),
                Arguments.of("⟨- [x] a\nb⟩", BlockStyle.TASK, "⟨- [x] a\n- [ ] b⟩"),
                // quotes
                Arguments.of("a‸", BlockStyle.QUOTE, "> a‸"),
                Arguments.of("> a‸", BlockStyle.QUOTE, "a‸"),
                Arguments.of(">a‸", BlockStyle.QUOTE, "a‸"),
                Arguments.of("> > a‸", BlockStyle.QUOTE, "> a‸"),
                Arguments.of("- a‸", BlockStyle.QUOTE, "> - a‸"),
                Arguments.of("> - a‸", BlockStyle.BULLET, "> a‸"),
                Arguments.of("> a‸", BlockStyle.BULLET, "> - a‸"),
                Arguments.of("> a‸", BlockStyle.NUMBERED, "> 1. a‸"),
                Arguments.of("⟨a\nb⟩", BlockStyle.QUOTE, "> ⟨a\n> b⟩"),
                Arguments.of("⟨> a\nb⟩", BlockStyle.QUOTE, "⟨> a\n> b⟩"),
                Arguments.of("‸", BlockStyle.QUOTE, "> ‸"),
                Arguments.of("  a‸", BlockStyle.QUOTE, "  > a‸"),
                Arguments.of("  > a‸", BlockStyle.QUOTE, "  a‸"),
                Arguments.of(">\ta‸", BlockStyle.QUOTE, "a‸"),
            )

        @JvmStatic
        fun tasks(): Stream<Arguments> =
            Stream.of(
                case("- [ ] a‸", "- [x] a‸"),
                case("- [x] a‸", "- [ ] a‸"),
                case("- [X] a‸", "- [ ] a‸"),
                case("- a‸", "- [ ] a‸"),
                case("* a‸", "* [ ] a‸"),
                case("1. a‸", "1. [ ] a‸"),
                case("a‸", "- [ ] a‸"),
                case("  - a‸", "  - [ ] a‸"),
                case("-   a‸", "-   [ ] a‸"),
                case("-‸", "- [ ] ‸"),
                case("‸", "- [ ] ‸"),
                case("> a‸", "> - [ ] a‸"),
                case("> - [ ] a‸", "> - [x] a‸"),
                case("1. [x] a‸", "1. [ ] a‸"),
                case("⟨- [ ] a\n- [x] b⟩", "⟨- [x] a\n- [x] b⟩"),
                case("⟨- [x] a\n- [x] b⟩", "⟨- [ ] a\n- [ ] b⟩"),
                case("⟨- [ ] a\n- [ ] b⟩", "⟨- [x] a\n- [x] b⟩"),
                case("⟨- [x] a\nb⟩", "⟨- [ ] a\n- [ ] b⟩"),
                case("⟨- [ ] a\nb⟩", "⟨- [x] a\n- [x] b⟩"),
                case("⟨a\n- b\n1. c⟩", "- [ ] ⟨a\n- [ ] b\n1. [ ] c⟩"),
                case("⟨a\n\nb⟩", "- [ ] ⟨a\n\n- [ ] b⟩"),
                case("- [ ]‸", "- [x]‸"),
                case("- [ ] 日本‸", "- [x] 日本‸"),
            )

        @JvmStatic
        fun codeBlocks(): Stream<Arguments> =
            Stream.of(
                case("‸", "```\n‸\n```"),
                case("foo‸", "foo\n```\n‸\n```"),
                case("foo\n‸\nbar", "foo\n```\n‸\n```\nbar"),
                case("a‸b", "a\n```\n‸\n```\nb"),
                case("⟨a b⟩", "```‸\na b\n```"),
                case("x ⟨a⟩ y", "x \n```‸\na\n```\n y"),
                case("⟨a\nb\n⟩c", "```‸\na\nb\n```\nc"),
                case("⟨a\nb⟩\nc", "```‸\na\nb\n```\nc"),
                case("⟨```x```⟩", "````‸\n```x```\n````"),
                case("⟨`a`⟩", "```‸\n`a`\n```"),
                case("⟨````⟩", "`````‸\n````\n`````"),
                case("⟨`a ```` b `⟩", "`````‸\n`a ```` b `\n`````"),
                case("⟨` a ```⟩", "````‸\n` a ```\n````"),
                case("⟨``` a `⟩", "````‸\n``` a `\n````"),
                case("p\n⟨code⟩", "p\n```‸\ncode\n```"),
                case("⟨\n⟩x", "```\n‸\n```\nx"),
                case("日本‸", "日本\n```\n‸\n```"),
            )

        @JvmStatic
        fun rules(): Stream<Arguments> =
            Stream.of(
                case("‸", "\n---\n‸"),
                case("para‸", "para\n\n---\n‸"),
                case("para\n‸", "para\n\n---\n‸"),
                case("para\n\n‸", "para\n\n---\n‸"),
                case("‸foo", "\n---\n‸foo"),
                case("foo‸bar", "foo\n\n---\n‸bar"),
                case("⟨sel⟩", "\n---\n‸"),
                case("a⟨sel⟩b", "a\n\n---\n‸b"),
                case("a\n‸\nb", "a\n\n---\n‸\nb"),
                case("‸\nfoo", "\n---\n‸\nfoo"),
                case("a\n\n‸b", "a\n\n---\n‸b"),
                case("- item‸", "- item\n\n---\n‸"),
            )
    }
}
