package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.core.highlight.assertFast
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.appliedTo
import dev.sluide.editors.markupediting.unmark
import javafx.scene.control.IndexRange
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals

/** Tab, Shift+Tab and Enter in an AsciiDoc table ([AsciidocTableKeys]). */
class AsciidocTableKeysTest {
    /** [key] on [marked], also in a document around it, which must give the same result around it. */
    private fun press(
        marked: String,
        action: (String, IndexRange) -> TextChange?,
    ): String? {
        val (text, selection) = unmark(marked)
        val bare = action(text, selection).appliedTo(text)
        val wrapped = unmark("intro\n\n$marked\n\nafter")
        val inDocument = action(wrapped.first, wrapped.second).appliedTo(wrapped.first)
        assertEquals(bare?.let { "intro\n\n$it\n\nafter" }, inDocument, "the same table inside a document")
        return bare
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tab")
    fun `Tab selects the next cell`(
        name: String,
        marked: String,
        expected: String?,
    ) {
        assertEquals(expected, press(marked) { t, s -> AsciidocTableKeys.tab(t, s, outdent = false) })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("shiftTab")
    fun `Shift+Tab selects the previous cell`(
        name: String,
        marked: String,
        expected: String?,
    ) {
        assertEquals(expected, press(marked) { t, s -> AsciidocTableKeys.tab(t, s, outdent = true) })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("enter")
    fun `Enter adds a row below the caret's and goes to its first cell`(
        name: String,
        marked: String,
        expected: String?,
    ) {
        assertEquals(expected, press(marked) { t, s -> AsciidocTableKeys.enter(t, s) })
    }

    @Test
    fun `Tab after Tab goes on from the selected cell`() {
        var marked = "[cols=\"2*\"]\n|===\n| ‸a\n| b\n\n| c\n| d\n|==="
        val seen = mutableListOf<String>()
        repeat(4) {
            val (text, selection) = unmark(marked)
            marked = AsciidocTableKeys.tab(text, selection, outdent = false).appliedTo(text)!!
            seen += marked.substringAfter("⟨", "").substringBefore("⟩")
        }

        assertEquals(listOf("b", "c", "d", ""), seen)
    }

    @Test
    fun `Tab into an a cell whose text starts on the next line selects the text without its indentation`() {
        val (text, selection) = unmark("[cols=\"2*\"]\n|===\n| ‸x\na|\n  * item\n|===")

        val change = AsciidocTableKeys.tab(text, selection, outdent = false)!!

        assertEquals("* item", text.substring(change.selection.start, change.selection.end))
    }

    @Test
    fun `Tab and Enter in a table of five thousand rows run in linear time`() {
        val body = (1..5_000).joinToString("\n\n") { "| row $it\n| b$it\n| c$it" }
        val text = "[%header,cols=\"3*\"]\n|===\n| h1\n| h2\n| h3\n\n$body\n|===\n"
        val middle = text.indexOf("| b2500") + 3
        val last = text.indexOf("\n|===\n", text.length / 2) - 1
        assertFast("table keys", { source ->
            AsciidocTableKeys.tab(text, IndexRange(middle, middle), outdent = false)
            AsciidocTableKeys.tab(text, IndexRange(last, last), outdent = false)
            AsciidocTableKeys.enter(text, IndexRange(middle, middle))
            source.length.let { emptyList() }
        }, text)
    }

    companion object {
        private fun case(
            name: String,
            marked: String,
            expected: String?,
        ): Arguments = Arguments.of(name, marked, expected)

        @JvmStatic
        fun tab(): Stream<Arguments> =
            Stream.of(
                case(
                    "in a cell per line table",
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                    "[cols=\"2*\"]\n|===\n| a\n| ⟨b⟩\n\n| c\n| d\n|===",
                ),
                case(
                    "with the caret anywhere in the cell",
                    "[cols=\"2*\"]\n|===\n| ‸a\n| b\n\n| c\n| d\n|===",
                    "[cols=\"2*\"]\n|===\n| a\n| ⟨b⟩\n\n| c\n| d\n|===",
                ),
                case(
                    "with the cell's text selected",
                    "[cols=\"2*\"]\n|===\n| ⟨a⟩\n| b\n\n| c\n| d\n|===",
                    "[cols=\"2*\"]\n|===\n| a\n| ⟨b⟩\n\n| c\n| d\n|===",
                ),
                case(
                    "into the next row",
                    "[cols=\"2*\"]\n|===\n| a\n| b‸\n\n| c\n| d\n|===",
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| ⟨c⟩\n| d\n|===",
                ),
                case(
                    "in a row per line table",
                    "|===\n| a‸ | b | c\n| d | e | f\n|===",
                    "|===\n| a | ⟨b⟩ | c\n| d | e | f\n|===",
                ),
                case(
                    "from a row to the next in a row per line table",
                    "|===\n| a | b | c‸\n| d | e | f\n|===",
                    "|===\n| a | b | c\n| ⟨d⟩ | e | f\n|===",
                ),
                case("to a cell of several lines", "|===\n| a‸\n| b\n  more\n|===", "|===\n| a\n| ⟨b\n  more⟩\n|==="),
                case("to an empty cell", "|===\n| a‸\n|\n| c\n|===", "|===\n| a\n|‸\n| c\n|==="),
                case("past a cell with a spec", "|===\n| a‸ a| b\n|===", "|===\n| a a| ⟨b⟩\n|==="),
                case(
                    "in the last cell adds a row and selects its first cell",
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d‸\n|===",
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d\n\n| ‸\n| \n|===",
                ),
                case(
                    "in the last cell of a table with a header",
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d‸\n|===",
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d\n\n| ‸\n| \n|===",
                ),
                case(
                    "in the last cell of a row per line table writes the normalised form",
                    "|===\n| a | b\n\n| c | d‸\n|===",
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| c\n| d\n\n| ‸\n| \n|===",
                ),
                case(
                    "in a table with a span goes on in text order",
                    "|===\n2+| a‸\n| b\n|===",
                    "|===\n2+| a\n| ⟨b⟩\n|===",
                ),
                case("in the last cell of a table with a span is not handled", "|===\n2+| a\n| b‸\n|===", null),
                case(
                    "with a selection from the table's very start",
                    "⟨|===\n| a⟩\n| b\n|===",
                    "|===\n| a\n| ⟨b⟩\n|===",
                ),
                case(
                    "with a selection that starts before the table and ends in a cell is not handled",
                    "x⟨y\n|===\n| a⟩\n| b\n|===",
                    null,
                ),
                case(
                    "with a selection that ends outside the tables is not handled",
                    "|===\n⟨| a\n|===\n\nplain⟩",
                    null,
                ),
                case(
                    "with a selection that reaches out of the table is not handled",
                    "x⟨y\n|===\n| a\n| b\n|===⟩",
                    null,
                ),
                case("on a fence is not handled", "|=‸==\n| a\n|===", null),
                case("on the attribute lines is not handled", "[col‸s=\"1*\"]\n|===\n| a\n|===", null),
                case("in a nested table is not handled", "|===\na|\n!===\n! x‸\n!===\n| b\n|===", null),
                case("outside a table is not handled", "plain‸ text\n\n|===\n| a\n|===", null),
            )

        @JvmStatic
        fun shiftTab(): Stream<Arguments> =
            Stream.of(
                case(
                    "to the previous cell",
                    "[cols=\"2*\"]\n|===\n| a\n| b‸\n\n| c\n| d\n|===",
                    "[cols=\"2*\"]\n|===\n| ⟨a⟩\n| b\n\n| c\n| d\n|===",
                ),
                case(
                    "into the row before",
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| c‸\n| d\n|===",
                    "[cols=\"2*\"]\n|===\n| a\n| ⟨b⟩\n\n| c\n| d\n|===",
                ),
                case(
                    "in the first cell stays and selects it",
                    "[cols=\"2*\"]\n|===\n| a‸\n| b\n|===",
                    "[cols=\"2*\"]\n|===\n| ⟨a⟩\n| b\n|===",
                ),
                case("in a row per line table", "|===\n| a | b | c‸\n|===", "|===\n| a | ⟨b⟩ | c\n|==="),
                case("outside a table is not handled", "plain‸ text", null),
            )

        @JvmStatic
        fun enter(): Stream<Arguments> =
            Stream.of(
                case(
                    "in a cell",
                    "[cols=\"2*\"]\n|===\n| a\n| b‸\n\n| c\n| d\n|===",
                    "[cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸\n| \n\n| c\n| d\n|===",
                ),
                case(
                    "in the header",
                    "[%header,cols=\"2*\"]\n|===\n| a‸\n| b\n\n| c\n| d\n|===",
                    "[%header,cols=\"2*\"]\n|===\n| a\n| b\n\n| ‸\n| \n\n| c\n| d\n|===",
                ),
                case("on the opening fence is the editor's", "[cols=\"2*\"]\n|=‸==\n| a\n|===", null),
                case("on the closing fence is the editor's", "[cols=\"2*\"]\n|===\n| a\n|=‸==", null),
                case("in a table with a span is the editor's", "|===\n2+| a‸\n|===", null),
                case("outside a table is the editor's", "plain‸ text", null),
                case("on a list item of an a cell is the list's", "[cols=\"1\"]\n|===\na|\n* one‸\n* two\n|===", null),
                case(
                    "on a list item of a cell of an a column is the list's",
                    "[cols=\"1a\"]\n|===\n|\n* one‸\n* two\n|===",
                    null,
                ),
                case(
                    "on a list item of a plain cell adds a row",
                    "[cols=\"1\"]\n|===\n|\n* one‸\n|===",
                    "[%noheader,cols=\"1\"]\n|===\n| * one\n\n| ‸\n|===",
                ),
                case(
                    "on a list item of a later a cell is the list's",
                    "[cols=\"2*\"]\n|===\n| plain\na|\n* one‸\n|===",
                    null,
                ),
                case(
                    "on a list item of a plain cell after an a cell adds a row",
                    "[cols=\"2*\"]\n|===\na|\n* one\n|\n* two‸\n|===",
                    "[cols=\"2*\"]\n|===\na|\n* one\n| * two\n\n| ‸\n| \n|===",
                ),
                case(
                    "on a text line of an a cell adds a row",
                    "[cols=\"1\"]\n|===\na|\none‸\n|===",
                    "[%noheader,cols=\"1\"]\n|===\na|\none\n\n| ‸\n|===",
                ),
            )
    }
}
