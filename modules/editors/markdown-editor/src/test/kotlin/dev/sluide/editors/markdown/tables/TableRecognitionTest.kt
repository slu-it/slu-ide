package dev.sluide.editors.markdown.tables

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Where the editor sees a table must agree with what the preview's parser renders as one. */
class TableRecognitionTest {
    private val table = "| a |\n| - |\n| 1 |"

    @ParameterizedTest(name = "{0}")
    @MethodSource("htmlBlocks")
    fun `an HTML block start ends the table, a type 7 tag stays a row`(
        line: String,
        isRow: Boolean,
    ) {
        val text = "$table\n$line"
        val loc = tableAt(text, 0)
        assertEquals(if (isRow) text else table, loc?.let { text.substring(it.start, it.end) })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("noTable")
    fun `lines the preview does not render as a table are left alone`(
        name: String,
        text: String,
    ) {
        assertNull(reformatTables(text, null))
        assertNull(tableAt(text, text.length))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formatted")
    fun `formats the tables the preview shows and keeps every prefix as written`(
        name: String,
        text: String,
        expected: String,
    ) {
        assertEquals(expected, reformatTables(text, null))
    }

    companion object {
        @JvmStatic
        fun htmlBlocks(): Stream<Arguments> =
            Stream.of(
                Arguments.of("<div>", false),
                Arguments.of("</div>", false),
                Arguments.of("<!-- end -->", false),
                Arguments.of("<?php x ?>", false),
                Arguments.of("<![CDATA[ x ]]>", false),
                Arguments.of("<span>x", true),
                Arguments.of("-\tx", false),
                Arguments.of("*\tx", false),
                Arguments.of("1.\tx", false),
                Arguments.of("#\tH", false),
                Arguments.of("\t- x", false),
            )

        @JvmStatic
        fun noTable(): Stream<Arguments> =
            Stream.of(
                Arguments.of("a heading with pipes", "# a | b\n--- | ---\n"),
                Arguments.of(
                    "a fence at column 0 ends a list item's fence",
                    "- item\n  ```\n  code\n```\n| a | b |\n|---|---|\n```\n",
                ),
                Arguments.of("indented code", "para\n\n    | a | b |\n    |---|---|"),
                Arguments.of("an under-indented line in a list item", "- item\n\n  | a |\n | - |\n | 1 |"),
                Arguments.of("an under-indented delimiter row", "- | a |\n| - |"),
            )

        @JvmStatic
        fun formatted(): Stream<Arguments> =
            Stream.of(
                Arguments.of(
                    "a table in a quote, code after it",
                    "> ```\n> x\n\n|a|\n|-|\n\n```\n|b|\n|-|\n```\n",
                    "> ```\n> x\n\n| a   |\n| --- |\n\n```\n|b|\n|-|\n```\n",
                ),
                Arguments.of(
                    "a tab prefix is kept",
                    "- item\n\n\t| a | b |\n\t|---|---|",
                    "- item\n\n\t| a   | b   |\n\t| --- | --- |",
                ),
                Arguments.of(
                    "a table after a table ended by an HTML comment",
                    "|a|\n|-|\n<!-- x -->\n|b|\n|-|",
                    "| a   |\n| --- |\n<!-- x -->\n| b   |\n| --- |",
                ),
            )
    }
}
