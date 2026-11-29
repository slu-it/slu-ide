package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/** What YAML Sort Keys reads off the text around SnakeYAML's marks. */
class YamlSortTextTest {
    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("blockScalars")
    fun `a block scalar ends on its last non-blank line`(
        name: String,
        marked: String,
        expected: String,
    ) {
        // ¦ is where SnakeYAML's end mark lies, § where the content must end
        val raw = marked.indexOf('¦')
        val text = marked.replace("¦", "").replace("§", "")
        val start = text.indexOf('|')
        val end = raw - (if (marked.indexOf('§') in 0 until raw) 1 else 0)
        val expectedAt = expected.indexOf('§') - (if (expected.indexOf('¦') in 0 until expected.indexOf('§')) 1 else 0)
        assertEquals(expectedAt, YamlSortText.trimTrailingBlanks(text, start, end))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("explicitKeys")
    fun `finds the question mark of an explicit key`(
        name: String,
        text: String,
        keyStart: Int,
        expected: Int,
    ) {
        assertEquals(expected, YamlSortText.explicitStart(text, keyStart))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("comments")
    fun `finds the comments directly above a key`(
        name: String,
        text: String,
        keyStart: Int,
        expected: Int,
    ) {
        assertEquals(expected, YamlSortText.attachedAbove(text, keyStart))
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("headers")
    fun `finds the keep indicator in a block scalar header`(
        name: String,
        text: String,
        expected: Boolean,
    ) {
        assertEquals(expected, YamlSortText.keepsBlankLines(text, 0))
    }

    @Test
    fun `a keep-chomped scalar ends before its last line break`() {
        assertEquals(4, YamlSortText.keepBlankLinesEnd("ab\n\n\nx", 2, 5))
        assertEquals(2, YamlSortText.keepBlankLinesEnd("ab\nx", 2, 3))
        assertEquals(4, YamlSortText.keepBlankLinesEnd("ab\r\n\r\nx", 2, 6))
        assertEquals(2, YamlSortText.keepBlankLinesEnd("ab", 2, 2))
        assertEquals(5, YamlSortText.keepBlankLinesEnd("ab\n  ", 2, 5))
        assertEquals(4, YamlSortText.keepBlankLinesEnd("ab\n\nx", 4, 4))
    }

    @Test
    fun `lineEnd stops at a line break or at the limit`() {
        assertEquals(2, YamlSortText.lineEnd("ab\ncd", 0, 5))
        assertEquals(5, YamlSortText.lineEnd("ab\ncd", 3, 5))
        assertEquals(2, YamlSortText.lineEnd("ab\r\ncd", 0, 6))
        assertEquals(3, YamlSortText.lineEnd("abcdef", 1, 3))
        assertEquals(1, YamlSortText.lineEnd("abcdef", 1, 1))
        assertEquals(0, YamlSortText.lineEnd("\nabc", 0, 4))
    }

    private fun tokens(
        text: String,
        from: Int = 0,
        to: Int = text.length,
        into: GapTokens = GapTokens(),
    ): List<Triple<Int, Int, Byte>> {
        YamlSortText.gapTokens(text, from, to, into)
        return (0 until into.size).map { Triple(into.starts[it], into.ends[it], into.kinds[it]) }
    }

    @Test
    fun `the gap tokens are the comma and the comments`() {
        assertEquals(
            listOf(
                Triple(0, 1, GapTokens.COMMA),
                Triple(2, 5, GapTokens.LINE),
                Triple(8, 11, GapTokens.LINE),
            ),
            tokens(", # a\n  # b\n"),
        )
        assertEquals(listOf(Triple(0, 3, GapTokens.LINE), Triple(5, 8, GapTokens.LINE)), tokens("# a\r\n# b"))
        assertEquals(listOf(Triple(0, 3, GapTokens.LINE)), tokens("# abc\n", 0, 3))
        assertEquals(emptyList<Triple<Int, Int, Byte>>(), tokens("  \n  "))
        assertEquals(emptyList<Triple<Int, Int, Byte>>(), tokens("x, # a"))
        assertEquals(listOf(Triple(0, 1, GapTokens.COMMA)), tokens(", x, # a"))
        assertEquals(listOf(Triple(3, 4, GapTokens.COMMA)), tokens("ab ,cd", 2, 6))
    }

    @Test
    fun `the gap tokens replace what the list held`() {
        val into = GapTokens()
        tokens("# a\n# b\n# c", into = into)
        assertEquals(3, into.size)
        assertEquals(listOf(Triple(0, 3, GapTokens.LINE)), tokens("# a", into = into))
        assertEquals(1, into.size)
    }

    companion object {
        @JvmStatic
        fun blockScalars(): Stream<Arguments> =
            Stream.of(
                Arguments.of("trailing blank lines", "b: |\n  x\n\n\n¦a: 1", "b: |\n  x§\n\n\na: 1"),
                Arguments.of("trailing spaces of the last line stay", "b: |\n  x  \n\n¦a", "b: |\n  x  §\n\na"),
                Arguments.of("CRLF", "b: |\r\n  x\r\n\r\n¦a", "b: |\r\n  x§\r\n\r\na"),
                Arguments.of("a header alone", "b: |\n\n¦a", "b: |§\n\na"),
                Arguments.of("an empty range", "b: |¦\n", "b: |§\n"),
                Arguments.of("no trailing line break", "b: |\n  x¦", "b: |\n  x§"),
                Arguments.of("the end inside the text", "b: |\n  x\n  y\n¦z", "b: |\n  x\n  y§\nz"),
                Arguments.of("a last line of blanks only", "b: |\n  x\n   \n¦a", "b: |\n  x§\n   \na"),
            )

        @JvmStatic
        fun headers(): Stream<Arguments> =
            Stream.of(
                Arguments.of("keep", "|+\n  x", true),
                Arguments.of("keep after an indentation indicator", ">2+\n  x", true),
                Arguments.of("keep before the indentation indicator", "|+2\n  x", true),
                Arguments.of("after an anchor and a tag", "&a !!str |+\n  x", true),
                Arguments.of("clip", "|\n  x+", false),
                Arguments.of("strip", ">-\n  x", false),
                Arguments.of("a plus in the next line only", "|\n+x", false),
                Arguments.of("a plus after a comment", "| # +\n  x", false),
                Arguments.of("no header on the line", "plain+\n", false),
                Arguments.of("a header on the next line is another scalar's", "plain\n|+\n", false),
                Arguments.of("a lone carriage return ends the line", "plain\r|+\n", false),
                Arguments.of("keep at the end of the text", "|+", true),
                Arguments.of("a plain scalar up to the end of the text", "plain", false),
                Arguments.of("a header without an indicator at the end of the text", "|", false),
                Arguments.of("keep before a carriage return", "|+\r\n  x", true),
            )

        @JvmStatic
        fun explicitKeys(): Stream<Arguments> =
            Stream.of(
                Arguments.of("at the start of the text", "? b\n: 1", 2, 0),
                Arguments.of("after a dash", "- ? b", 4, 2),
                Arguments.of("after a carriage return", "a: 1\r? b", 7, 5),
                Arguments.of("after a dash and a tab", "-\t? b", 4, 2),
                Arguments.of("after one letter", "x ? b", 4, 4),
                Arguments.of("after two dashes", "- - ? b", 6, 4),
                Arguments.of("at the start of a later line", "a: 1\n? b", 7, 5),
                Arguments.of("indented", "  ? b", 4, 2),
                Arguments.of("with the key on the next line", "?\n  b", 4, 0),
                Arguments.of("in a flow mapping", "{? b: 1}", 3, 1),
                Arguments.of("after a comma", "{a: 1, ? b}", 9, 7),
                Arguments.of("right after a comma", "{a: 1,? b}", 8, 6),
                Arguments.of("after a tab in a flow mapping", "{\t? b}", 4, 2),
                Arguments.of("a plain scalar that ends in a question mark", "q: why ?\nb: 1", 9, 9),
                Arguments.of("a question mark after text on its line", "k: v\n  x ? b", 11, 11),
                Arguments.of("the question mark is part of the key", "?b", 1, 1),
                Arguments.of("a key at the start of the text", "b: 1", 0, 0),
                Arguments.of("no question mark before", "a: 1\nb: 1", 5, 5),
            )

        @JvmStatic
        fun comments(): Stream<Arguments> =
            Stream.of(
                Arguments.of("one comment", "# c\nb: 1", 4, 0),
                Arguments.of("a lone question mark below", "# c\n?\n", 4, 0),
                Arguments.of("a tab-indented comment and key", "\t# c\n\tb: 1", 6, 1),
                Arguments.of("two comments", "# c1\n# c2\nb: 1", 10, 0),
                Arguments.of("a blank line between", "# c\n\nb: 1", 5, 5),
                Arguments.of("a whitespace-only line between", "# c\n  \nb: 1", 7, 7),
                Arguments.of("an indented comment", "  # c\n  b: 1", 8, 2),
                Arguments.of("a tab before the comment is a deeper comment", "\t# c\nb: 1", 5, 5),
                Arguments.of("a comment deeper than the key", "  # c\nb: 1", 6, 6),
                Arguments.of("a comment shallower than the key", "# c\n  b: 1", 6, 6),
                Arguments.of("CRLF", "# c\r\nb: 1", 5, 0),
                Arguments.of("a comment above a content line", "x: 1\n# c\nb: 1", 9, 5),
                Arguments.of("the previous line is no comment", "x: 1\nb: 1", 5, 5),
                Arguments.of("a trailing comment is not a comment line", "x: 1 # t\nb: 1", 9, 9),
                Arguments.of("a blank line stops the chain", "# a\n\n# b\nb: 1", 9, 5),
                Arguments.of("the key is not at the start of its line", "# c\n- b: 1", 6, 6),
                Arguments.of("the first line", "b: 1", 0, 0),
                Arguments.of("an empty line above", "\n# c\nb: 1", 5, 1),
            )
    }
}
