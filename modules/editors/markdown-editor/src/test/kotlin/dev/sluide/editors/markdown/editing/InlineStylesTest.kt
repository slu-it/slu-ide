package dev.sluide.editors.markdown.editing

import dev.sluide.editors.markupediting.case
import dev.sluide.editors.markupediting.checkChange
import dev.sluide.editors.markupediting.parseMarked
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals

internal class InlineStylesTest {
    private fun toggled(
        style: InlineStyle,
        input: String,
        expected: String,
    ) = checkChange(input, expected) { text, selection -> toggleInline(text, selection, style) }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("bold")
    fun `bold wraps and unwraps`(
        input: String,
        expected: String,
    ) = toggled(InlineStyle.BOLD, input, expected)

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("italic")
    fun `italic does not take the stars of bold`(
        input: String,
        expected: String,
    ) = toggled(InlineStyle.ITALIC, input, expected)

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("strike")
    fun `strikethrough wraps and unwraps`(
        input: String,
        expected: String,
    ) = toggled(InlineStyle.STRIKETHROUGH, input, expected)

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("code")
    fun `code uses a longer run than the backticks inside`(
        input: String,
        expected: String,
    ) = toggled(InlineStyle.CODE, input, expected)

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("caret")
    fun `a caret acts on the word at the caret`(
        input: String,
        expected: String,
    ) = toggled(InlineStyle.BOLD, input, expected)

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("lines")
    fun `several lines are wrapped per line outside their markers`(
        input: String,
        expected: String,
    ) = toggled(InlineStyle.BOLD, input, expected)

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("caretOtherStyles")
    fun `a caret acts on its word for every style`(
        style: InlineStyle,
        input: String,
        expected: String,
    ) = toggled(style, input, expected)

    @Test
    fun `a caret without a word is one insertion`() {
        val change = toggleInline("a  b", parseMarked("a ‸ b").selection, InlineStyle.BOLD)
        assertEquals(1, change.edits.size)
    }

    companion object {
        @JvmStatic
        fun bold(): Stream<Arguments> =
            Stream.of(
                case("foo ⟨bar⟩ baz", "foo **⟨bar⟩** baz"),
                case("foo **⟨bar⟩** baz", "foo ⟨bar⟩ baz"),
                case("foo ⟨**bar**⟩ baz", "foo ⟨bar⟩ baz"),
                case("⟨foo ⟩bar", "**⟨foo⟩** bar"),
                case("⟨ foo⟩", " **⟨foo⟩**"),
                case("⟨\tfoo\t⟩", "\t**⟨foo⟩**\t"),
                case("⟨**foo** ⟩", "⟨foo⟩ "),
                case("a⟨  ⟩b", "a  **‸**b"),
                case("*⟨x⟩*", "***⟨x⟩***"),
                case("***⟨x⟩***", "*⟨x⟩*"),
                case("⟨***⟩", "**⟨***⟩**"),
                case("a ⟨***⟩", "a **⟨***⟩**"),
                case("⟨**a**\nb**⟩", "⟨**a**\n**b**⟩**"),
                case("x⟨ foo⟩", "x **⟨foo⟩**"),
                case("⟨****⟩", "‸"),
                case("⟨日本語🐱⟩", "**⟨日本語🐱⟩**"),
                case("⟨a\nb⟩", "**⟨a**\n**b⟩**"),
                case("**⟨a\nb⟩**", "⟨a\nb⟩"),
                case("⟨foo⟩", "**⟨foo⟩**"),
                case("x ⟨foo⟩", "x **⟨foo⟩**"),
                case("⟨foo⟩ x", "**⟨foo⟩** x"),
            )

        @JvmStatic
        fun italic(): Stream<Arguments> =
            Stream.of(
                case("⟨x⟩", "*⟨x⟩*"),
                case("*⟨x⟩*", "⟨x⟩"),
                case("⟨*x*⟩", "⟨x⟩"),
                case("**⟨bold⟩**", "***⟨bold⟩***"),
                case("⟨**bold**⟩", "*⟨**bold**⟩*"),
                case("***⟨x⟩***", "**⟨x⟩**"),
                case("⟨***x***⟩", "⟨**x**⟩"),
                case("⟨**x*⟩", "*⟨**x*⟩*"),
                case("⟨*x**⟩", "*⟨*x**⟩*"),
                case("*⟨a⟩ b**", "**⟨a⟩* b**"),
                case("⟨**⟩", "*⟨**⟩*"),
                case("⟨***⟩", "⟨*⟩"),
                case("a *⟨b⟩* **c**", "a ⟨b⟩ **c**"),
            )

        @JvmStatic
        fun strike(): Stream<Arguments> =
            Stream.of(
                case("⟨a⟩", "~~⟨a⟩~~"),
                case("~~⟨a⟩~~", "⟨a⟩"),
                case("⟨~~a~~⟩", "⟨a⟩"),
                case("~⟨a⟩~", "~~~⟨a⟩~~~"),
                case("⟨~~~~⟩", "‸"),
            )

        @JvmStatic
        fun code(): Stream<Arguments> =
            Stream.of(
                case("⟨a⟩", "`⟨a⟩`"),
                case("`⟨a⟩`", "⟨a⟩"),
                case("⟨`a`⟩", "⟨a⟩"),
                case("⟨a`b⟩", "``⟨a`b⟩``"),
                case("⟨`a⟩", "`` ⟨`a⟩ ``"),
                case("⟨a`⟩", "`` ⟨a`⟩ ``"),
                case("⟨a``b`c⟩", "```⟨a``b`c⟩```"),
                case("``⟨a`b⟩``", "⟨a`b⟩"),
                case("⟨``a`b``⟩", "⟨a`b⟩"),
                case("⟨`` `a` ``⟩", "⟨`a`⟩"),
                case("a ⟨``⟩", "a ``` ⟨``⟩ ```"),
                case("⟨`` a``⟩", "⟨ a⟩"),
                case("⟨``a ``⟩", "⟨a ⟩"),
                case("⟨`` a ``⟩", "⟨a⟩"),
                case("⟨`  `⟩", "⟨  ⟩"),
                case("⟨``⟩", "``` ⟨``⟩ ```"),
                case("`⟨a⟩``", "``⟨a⟩```"),
            )

        @JvmStatic
        fun caret(): Stream<Arguments> =
            Stream.of(
                case("foo b‸ar baz", "foo **b‸ar** baz"),
                case("‸foo", "**‸foo**"),
                case("foo‸", "**foo‸**"),
                case("foo‸ bar", "**foo‸** bar"),
                case("foo ‸bar", "foo **‸bar**"),
                case("don't‸ stop", "**don't‸** stop"),
                case("snake_case‸", "**snake_case‸**"),
                case("'hi‸'", "'**hi‸**'"),
                case("'hi'‸", "'**hi**'‸"),
                case("_it‸_", "_**it‸**_"),
                case("__‸", "__**‸**"),
                case("v2‸", "**v2‸**"),
                case("日本語‸", "**日本語‸**"),
                case("日‸本語 x", "**日‸本語** x"),
                case("𠀀‸𠀁", "**𠀀‸𠀁**"),
                case("x 🐱‸", "x 🐱**‸**"),
                case("a ‸ b", "a **‸** b"),
                case("‸", "**‸**"),
                case("foo.‸", "foo.**‸**"),
                case("**fo‸o**", "fo‸o"),
                case("**‸**", "‸"),
                case("a\n‸\nb", "a\n**‸**\nb"),
                case("x\nfo‸o\ny", "x\n**fo‸o**\ny"),
            )

        @JvmStatic
        fun lines(): Stream<Arguments> =
            Stream.of(
                case("⟨a\n\nb⟩", "**⟨a**\n\n**b⟩**"),
                case("⟨- a\n- b⟩", "- **⟨a**\n- **b⟩**"),
                case("⟨1. a\n2. b⟩", "1. **⟨a**\n2. **b⟩**"),
                case("⟨> a\n> b⟩", "> **⟨a**\n> **b⟩**"),
                case("⟨> > a⟩", "> > **⟨a⟩**"),
                case("⟨## a⟩", "## **⟨a⟩**"),
                case("⟨  - a\n  - b⟩", "  - **⟨a**\n  - **b⟩**"),
                case("⟨- [ ] a⟩", "- [ ] **⟨a⟩**"),
                case("⟨- [x] a⟩", "- [x] **⟨a⟩**"),
                case("⟨- ⟩", "- **‸**"),
                case("⟨- **a**\n- **b**⟩", "- ⟨a\n- b⟩"),
                case("⟨- **a**\n- b⟩", "- ⟨**a**\n- **b⟩**"),
                case("- a\n⟨b\n⟩c", "- a\n**⟨b⟩**\nc"),
                case("⟨a  \n  b⟩", "**⟨a**  \n  **b⟩**"),
            )

        @JvmStatic
        fun caretOtherStyles(): Stream<Arguments> =
            Stream.of(
                Arguments.of(InlineStyle.ITALIC, "fo‸o", "*fo‸o*"),
                Arguments.of(InlineStyle.ITALIC, "*fo‸o*", "fo‸o"),
                Arguments.of(InlineStyle.ITALIC, "**fo‸o**", "***fo‸o***"),
                Arguments.of(InlineStyle.ITALIC, "‸", "*‸*"),
                Arguments.of(InlineStyle.ITALIC, "**‸**", "***‸***"),
                Arguments.of(InlineStyle.STRIKETHROUGH, "fo‸o", "~~fo‸o~~"),
                Arguments.of(InlineStyle.STRIKETHROUGH, "~~fo‸o~~", "fo‸o"),
                Arguments.of(InlineStyle.STRIKETHROUGH, "‸", "~~‸~~"),
                Arguments.of(InlineStyle.CODE, "fo‸o", "`fo‸o`"),
                Arguments.of(InlineStyle.CODE, "`fo‸o`", "fo‸o"),
                Arguments.of(InlineStyle.CODE, "‸", "`‸`"),
                Arguments.of(InlineStyle.CODE, "``‸``", "‸"),
            )
    }
}
