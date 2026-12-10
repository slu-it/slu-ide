package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.markupediting.case
import dev.sluide.editors.markupediting.checkChange
import javafx.scene.control.IndexRange
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertFailsWith

internal class BlockStylesTest {
    @ParameterizedTest(name = "{1}: {0} -> {2}")
    @MethodSource("sections")
    fun `a section marker is replaced by the level's, a paragraph has none`(
        input: String,
        markers: Int,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> setSection(text, selection, markers) }

    @ParameterizedTest(name = "{1}: {0} -> {2}")
    @MethodSource("blocks")
    fun `a list style is toggled on the selected lines`(
        input: String,
        style: BlockStyle,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> toggleBlock(text, selection, style) }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("checklists")
    fun `toggle checklist flips the boxes and makes lines checklist items`(
        input: String,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> toggleChecklist(text, selection) }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("quotes")
    fun `a quote is toggled with a delimiter line above and below`(
        input: String,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> toggleQuote(text, selection) }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("codeBlocks")
    fun `a code block stands on its own lines with blank lines around`(
        input: String,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> insertCodeBlock(text, selection) }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("sourceBlocks")
    fun `a source block has a source attribute line with the language`(
        input: String,
        language: String,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> insertSourceBlock(text, selection, language) }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Admonition::class)
    fun `an admonition is its label in brackets over an example block`(kind: Admonition) {
        val label = kind.name
        checkChange("⟨a⟩", "[$label]\n====\n⟨a⟩\n====") { text, selection ->
            insertAdmonition(text, selection, kind)
        }
    }

    @Test
    fun `a section marker count past the six equals signs is refused`() {
        listOf(-1, 7).forEach { markers ->
            assertFailsWith<IllegalArgumentException>("$markers") { setSection("a", IndexRange(0, 0), markers) }
        }
    }

    @Test
    fun `a sidebar is a block of asterisks and an example a block of equals signs`() {
        checkChange("⟨a⟩", "****\n⟨a⟩\n****") { text, selection -> insertSidebar(text, selection) }
        checkChange("⟨a⟩", "====\n⟨a⟩\n====") { text, selection -> insertExample(text, selection) }
    }

    @Test
    fun `a block around a block of the same delimiter uses a longer one`() {
        checkChange("⟨[NOTE]\n====\na\n====⟩", "=====\n⟨[NOTE]\n====\na\n====⟩\n=====") { text, selection ->
            insertExample(text, selection)
        }
        checkChange("⟨[NOTE]\n====\na\n====⟩", "[TIP]\n=====\n⟨[NOTE]\n====\na\n====⟩\n=====") { text, selection ->
            insertAdmonition(text, selection, Admonition.TIP)
        }
        checkChange("⟨****\na\n****⟩", "*****\n⟨****\na\n****⟩\n*****") { text, selection ->
            insertSidebar(text, selection)
        }
        checkChange("⟨----\na\n----⟩", "[source,kt]\n-----\n⟨----\na\n----⟩\n-----") { text, selection ->
            insertSourceBlock(text, selection, "kt")
        }
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("rules")
    fun `a rule is a line of three quotes of its own after the selection`(
        input: String,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> insertRule(text, selection) }

    companion object {
        private fun section(
            input: String,
            markers: Int,
            expected: String,
        ) = Arguments.of(input, markers, expected)

        private fun block(
            input: String,
            style: BlockStyle,
            expected: String,
        ) = Arguments.of(input, style, expected)

        @JvmStatic
        fun sections(): Stream<Arguments> =
            Stream.of(
                section("‸Title", 1, "= ‸Title"),
                section("‸Title", 2, "== ‸Title"),
                section("‸x", 6, "====== ‸x"),
                section("= ‸Title", 2, "== ‸Title"),
                section("# ‸Title", 2, "== ‸Title"),
                section("### ‸Title", 2, "== ‸Title"),
                section("== ‸Title", 0, "‸Title"),
                section("# ‸Title", 0, "‸Title"),
                section("== ‸Title", 2, "‸Title"),
                section("‸x", 0, "‸x"),
                section("‸==x", 3, "=== ‸==x"),
                section("‸", 2, "== ‸"),
                section("⟨a\n\nb⟩", 3, "=== ⟨a\n\n=== b⟩"),
                section("⟨====\na\n====⟩", 2, "⟨====\n== a\n====⟩"),
                section("⟨----⟩", 2, "⟨----⟩"),
                section("⟨== a\n=== b⟩", 2, "⟨== a\n== b⟩"),
                section("⟨== a\n== b⟩", 2, "⟨a\nb⟩"),
                section("⟨== a\nb⟩", 0, "⟨a\nb⟩"),
            )

        @JvmStatic
        fun blocks(): Stream<Arguments> =
            Stream.of(
                block("⟨a⟩", BlockStyle.BULLET, "* ⟨a⟩"),
                block("⟨a\nb⟩", BlockStyle.BULLET, "* ⟨a\n* b⟩"),
                block("⟨a\n\nb⟩", BlockStyle.BULLET, "* ⟨a\n\n* b⟩"),
                block("  ⟨a⟩", BlockStyle.BULLET, "  * ⟨a⟩"),
                block("* ⟨a⟩", BlockStyle.BULLET, "⟨a⟩"),
                block("- ⟨a⟩", BlockStyle.BULLET, "⟨a⟩"),
                block("⟨* a\nb⟩", BlockStyle.BULLET, "⟨* a\n* b⟩"),
                block(". ⟨a⟩", BlockStyle.BULLET, "* ⟨a⟩"),
                block("1. ⟨a⟩", BlockStyle.BULLET, "* ⟨a⟩"),
                block("10. ⟨a⟩", BlockStyle.CHECKLIST, "* [ ] ⟨a⟩"),
                block("⟨- a\nb⟩", BlockStyle.BULLET, "⟨- a\n* b⟩"),
                block("⟨1. a\nb⟩", BlockStyle.NUMBERED, "⟨1. a\n. b⟩"),
                block(". [ ] ⟨a⟩", BlockStyle.NUMBERED, ". ⟨a⟩"),
                block("* [x] ⟨a⟩", BlockStyle.BULLET, "* ⟨a⟩"),
                block("⟨a⟩", BlockStyle.NUMBERED, ". ⟨a⟩"),
                block("⟨a\nb⟩", BlockStyle.NUMBERED, ". ⟨a\n. b⟩"),
                block("* ⟨a⟩", BlockStyle.NUMBERED, ". ⟨a⟩"),
                block("** ⟨a⟩", BlockStyle.NUMBERED, ".. ⟨a⟩"),
                block(". ⟨a⟩", BlockStyle.NUMBERED, "⟨a⟩"),
                block("1. ⟨a⟩", BlockStyle.NUMBERED, "⟨a⟩"),
                block("⟨a⟩", BlockStyle.CHECKLIST, "* [ ] ⟨a⟩"),
                block("* ⟨a⟩", BlockStyle.CHECKLIST, "* [ ] ⟨a⟩"),
                block(". ⟨a⟩", BlockStyle.CHECKLIST, "* [ ] ⟨a⟩"),
                block("* [x] ⟨a⟩", BlockStyle.CHECKLIST, "⟨a⟩"),
                block("⟨a\n* [ ] b⟩", BlockStyle.CHECKLIST, "* [ ] ⟨a\n* [ ] b⟩"),
                // Delimiter runs are no list markers.
                block("⟨****\na\n****⟩", BlockStyle.NUMBERED, "⟨****\n. a\n****⟩"),
                block("⟨....⟩", BlockStyle.BULLET, "⟨....⟩"),
                block("⟨----\na⟩", BlockStyle.BULLET, "⟨----\n* a⟩"),
                block("⟨====\na\n====⟩", BlockStyle.CHECKLIST, "⟨====\n* [ ] a\n====⟩"),
                block("10.‸", BlockStyle.BULLET, "* 10.‸"),
            )

        @JvmStatic
        fun checklists(): Stream<Arguments> =
            Stream.of(
                case("* ‸a", "* [ ] ‸a"),
                case("- ‸a", "- [ ] ‸a"),
                case("** ‸a", "** [ ] ‸a"),
                case(". ‸a", "* [ ] ‸a"),
                case("1. ‸a", "* [ ] ‸a"),
                case(".. ‸a", "** [ ] ‸a"),
                case("  . ‸a", "  * [ ] ‸a"),
                case(". [ ] ‸a", "* [x] ‸a"),
                case("⟨. a\n* b⟩", "⟨* [ ] a\n* [ ] b⟩"),
                case("‸a", "* [ ] ‸a"),
                case("  ‸a", "  * [ ] ‸a"),
                case("*‸", "* [ ] ‸"),
                case("* [ ] ‸a", "* [x] ‸a"),
                case("* [x] ‸a", "* [ ] ‸a"),
                case("* [X] ‸a", "* [ ] [X] ‸a"),
                case("* [*] ‸a", "* [ ] ‸a"),
                case("⟨* [x] a\n* b⟩", "⟨* [ ] a\n* [ ] b⟩"),
                case("⟨* [x] a\n* [ ] b⟩", "⟨* [x] a\n* [x] b⟩"),
                case("⟨* [ ] a\nb⟩", "⟨* [x] a\n* [x] b⟩"),
                case("⟨a\n\nb⟩", "* [ ] ⟨a\n\n* [ ] b⟩"),
                case("⟨****\na\n****⟩", "⟨****\n* [ ] a\n****⟩"),
            )

        @JvmStatic
        fun quotes(): Stream<Arguments> =
            Stream.of(
                case("⟨a⟩", "____\n⟨a⟩\n____"),
                case("⟨a\nb⟩", "____\n⟨a\nb⟩\n____"),
                case("‸", "____\n‸\n____"),
                case("x\n⟨a⟩\ny", "x\n\n____\n⟨a⟩\n____\n\ny"),
                case("x\n\n⟨a⟩\n\ny", "x\n\n____\n⟨a⟩\n____\n\ny"),
                case("____\n⟨a⟩\n____", "⟨a⟩"),
                case("⟨a⟩\nb", "____\n⟨a⟩\n____\n\nb"),
                case("____\n⟨a⟩", "____\n\n_____\n⟨a⟩\n_____"),
                case("____\n⟨a⟩\nb", "____\n\n_____\n⟨a⟩\n_____\n\nb"),
                case("_____\n⟨a⟩\n____", "_____\n\n______\n⟨a⟩\n______\n\n____"),
                case("____\na\n____\n\n⟨b⟩", "____\na\n____\n\n____\n⟨b⟩\n____"),
                case("_____\n____\na\n____\n\n⟨b⟩", "_____\n____\na\n____\n\n______\n⟨b⟩\n______"),
                case("____\n_____\n⟨a⟩", "____\n_____\n\n______\n⟨a⟩\n______"),
                case("⟨____\na\n____⟩", "_____\n⟨____\na\n____⟩\n_____"),
                case("⟨_____\n____\na⟩", "______\n⟨_____\n____\na⟩\n______"),
                case("_____\n⟨a⟩\n_____", "⟨a⟩"),
                case("____\na\n____\n⟨b⟩\n____\nc\n____", "____\na\n____\n\n____\n⟨b⟩\n____\n\n____\nc\n____"),
                case("____\na\n____\nb\n____\n⟨c⟩\n____", "____\na\n____\nb\n⟨c⟩"),
                case("x\n⟨b⟩\nx", "x\n\n____\n⟨b⟩\n____\n\nx"),
                case("_____\n____\na\n____\n⟨b⟩\n____", "_____\n____\na\n____\n\n______\n⟨b⟩\n______\n\n____"),
                case("_____\n____\n⟨a⟩\n____\n_____", "_____\n⟨a⟩\n_____"),
                case("x\n⟨a⟩\n____", "x\n\n____\n⟨a⟩\n____\n\n____"),
                case("____\n⟨a\nb⟩\n____", "⟨a\nb⟩"),
                case("____\na‸\n____", "a‸"),
                case("x\n\n____\n⟨a⟩\n____\n\ny", "x\n\n⟨a⟩\n\ny"),
            )

        @JvmStatic
        fun codeBlocks(): Stream<Arguments> =
            Stream.of(
                case("⟨a⟩", "----\n⟨a⟩\n----"),
                case("⟨a\nb⟩", "----\n⟨a\nb⟩\n----"),
                case("‸", "----\n‸\n----"),
                case("x\n‸", "x\n\n----\n‸\n----"),
                case("a‸b", "ab\n\n----\n‸\n----"),
                case("a‸b\nc", "ab\n\n----\n‸\n----\n\nc"),
                case("a\n⟨b⟩\nc", "a\n\n----\n⟨b⟩\n----\n\nc"),
                case("a\n\n⟨b⟩\n\nc", "a\n\n----\n⟨b⟩\n----\n\nc"),
                case("⟨a⟩\nb", "----\n⟨a⟩\n----\n\nb"),
                case("x\n⟨a⟩", "x\n\n----\n⟨a⟩\n----"),
                case("⟨a\n⟩b", "----\n⟨a⟩\n----\n\nb"),
                case("⟨----\na\n----⟩", "-----\n⟨----\na\n----⟩\n-----"),
                case("----\n⟨a⟩", "----\n\n-----\n⟨a⟩\n-----"),
            )

        @JvmStatic
        fun sourceBlocks(): Stream<Arguments> =
            Stream.of(
                Arguments.of("⟨a⟩", "kotlin", "[source,kotlin]\n----\n⟨a⟩\n----"),
                Arguments.of("‸", "java", "[source,java]\n----\n‸\n----"),
                Arguments.of("⟨a⟩", "", "[source]\n----\n⟨a⟩\n----"),
                Arguments.of("⟨a⟩", "  ", "[source]\n----\n⟨a⟩\n----"),
                Arguments.of("⟨a⟩", " c++ ", "[source,c++]\n----\n⟨a⟩\n----"),
                Arguments.of("⟨a⟩", "a],b\nc", "[source,abc]\n----\n⟨a⟩\n----"),
                Arguments.of("x\n⟨a⟩", "go", "x\n\n[source,go]\n----\n⟨a⟩\n----"),
            )

        @JvmStatic
        fun rules(): Stream<Arguments> =
            Stream.of(
                case("‸", "'''‸"),
                case("a‸", "a\n\n'''‸"),
                case("a‸\nb", "a\n\n'''‸\n\nb"),
                case("a\n‸", "a\n\n'''‸"),
                case("a\n\n‸\n\nb", "a\n\n'''‸\n\nb"),
                case("⟨a⟩", "a\n\n'''‸"),
                case("⟨\nb⟩", "\nb\n\n'''‸"),
                case("⟨a\nb⟩\nc", "a\nb\n\n'''‸\n\nc"),
            )
    }
}
