package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The reusable pieces under JSON Reformat and Minify: scope, token reader, builder, caret. */
class JsonFormatPiecesTest {
    private fun analyze(
        text: String,
        strict: Boolean = false,
        selection: FormatScope? = null,
    ) = JsonScope.analyze(text, strict, 0, text.length, selection) { false }

    private fun tokens(
        text: String,
        mode: JsonTokenReader.Mode,
    ): List<String> {
        val reader = JsonTokenReader(text, 0, text.length, mode)
        val result = ArrayList<String>()
        while (reader.next()) result.add("${reader.kind}:${text.substring(reader.start, reader.end)}")
        return result
    }

    @Test
    fun `the scope of a valid text without a selection is the whole`() {
        assertEquals(JsonScope.Result.Whole, analyze("[1]"))
        assertEquals(JsonScope.Result.Whole, analyze("[1]", selection = FormatScope(0, 99)))
    }

    @Test
    fun `a selection of exactly the root value gives the root`() {
        assertEquals(JsonScope.Result.Span(0, 5), analyze("[1,2]\n", selection = FormatScope(0, 5)))
    }

    @Test
    fun `a selection of exactly a nested value gives it`() {
        assertEquals(JsonScope.Result.Span(5, 10), analyze("{\"a\":[1,2]}", selection = FormatScope(5, 10)))
    }

    @Test
    fun `the scope stack grows past its first size`() {
        val text = "[".repeat(40) + "1" + "]".repeat(40)
        assertEquals(JsonScope.Result.Span(40, 41), analyze(text, selection = FormatScope(40, 41)))
        assertEquals(JsonScope.Result.Span(39, 42), analyze(text, selection = FormatScope(39, 40)))
    }

    @Test
    fun `a strict parse reports the first of a trailing comma and a comment by position`() {
        assertEquals(JsonScope.Result.SyntaxError(2), analyze("[1,\n/* c */]", strict = true))
    }

    @Test
    fun `a strict parse reports a comment before a later syntax error`() {
        assertEquals(JsonScope.Result.SyntaxError(3), analyze("[1 // c\n 2]", strict = true))
        assertEquals(JsonScope.Result.SyntaxError(9), analyze("[1 // c\n 2]"))
    }

    @Test
    fun `a strict parse reports a comment at the very start and keeps the first one`() {
        assertEquals(JsonScope.Result.SyntaxError(0), analyze("// c\n1", strict = true))
        assertEquals(JsonScope.Result.SyntaxError(0), analyze("/*a*/ [1, /*b*/ 2]", strict = true))
    }

    @Test
    fun `a lenient parse accepts comments and trailing commas`() {
        assertEquals(JsonScope.Result.Whole, analyze("[1, /* c */ ]"))
    }

    @Test
    fun `the reader gives the significant tokens`() {
        assertEquals(
            listOf("BEGIN_ARRAY:[", "NUMBER:1", "COMMA:,", "NUMBER:2", "COMMA:,", "END_ARRAY:]"),
            tokens("[1 /*a*/, 2, // b\n]", JsonTokenReader.Mode.SIGNIFICANT),
        )
    }

    @Test
    fun `the minified reader drops trailing commas also behind comments`() {
        assertEquals(
            listOf("BEGIN_ARRAY:[", "NUMBER:1", "COMMA:,", "NUMBER:2", "END_ARRAY:]"),
            tokens("[1, 2, /* a */ // b\n]", JsonTokenReader.Mode.MINIFIED),
        )
        assertEquals(
            listOf(
                "BEGIN_OBJECT:{",
                "STRING:\"a\"",
                "COLON::",
                "NUMBER:1",
                "COMMA:,",
                "STRING:\"b\"",
                "COLON::",
                "NUMBER:2",
                "END_OBJECT:}",
            ),
            tokens("{\"a\":1 /* x */ , /* y */ \"b\":2,}", JsonTokenReader.Mode.MINIFIED),
        )
    }

    @Test
    fun `the minified reader ends cleanly on a comma at the end of the text`() {
        assertEquals(listOf("BEGIN_ARRAY:[", "NUMBER:1", "COMMA:,"), tokens("[1,", JsonTokenReader.Mode.MINIFIED))
        assertEquals(
            listOf("BEGIN_ARRAY:[", "NUMBER:1", "COMMA:,"),
            tokens("[1, /* c */", JsonTokenReader.Mode.MINIFIED),
        )
    }

    @Test
    fun `the all reader gives tokens and comments in order`() {
        assertEquals(
            listOf("BEGIN_ARRAY:[", "NUMBER:1", "LINE_COMMENT:// b", "COMMA:,", "BLOCK_COMMENT:/*a*/", "NUMBER:2"),
            tokens("[1 // b\n, /*a*/ 2", JsonTokenReader.Mode.ALL),
        )
    }

    @Test
    fun `the reader without commas gives tokens and comments`() {
        assertEquals(
            listOf("BEGIN_ARRAY:[", "NUMBER:1", "LINE_COMMENT:// b", "BLOCK_COMMENT:/*a*/", "NUMBER:2", "END_ARRAY:]"),
            tokens("[1 // b\n, /*a*/ 2]", JsonTokenReader.Mode.ALL_WITHOUT_COMMAS),
        )
    }

    @Test
    fun `the reader gives a comma before a comment in the plain modes`() {
        assertEquals(
            listOf("BEGIN_ARRAY:[", "NUMBER:1", "COMMA:,", "NUMBER:2"),
            tokens("[1 // b\n, /*a*/ 2", JsonTokenReader.Mode.SIGNIFICANT),
        )
        assertEquals(
            listOf("BEGIN_ARRAY:[", "NUMBER:1", "COMMA:,", "NUMBER:2"),
            tokens("[1 // b\n, /*a*/ 2", JsonTokenReader.Mode.MINIFIED),
        )
    }

    @Test
    fun `the minified reader skips a line comment and a block comment on their own before a closing bracket`() {
        val minified = JsonTokenReader.Mode.MINIFIED
        assertEquals(listOf("BEGIN_ARRAY:[", "NUMBER:1", "END_ARRAY:]"), tokens("[1, // b\n]", minified))
        assertEquals(listOf("BEGIN_ARRAY:[", "NUMBER:1", "END_ARRAY:]"), tokens("[1, /* a */]", minified))
    }

    @Test
    fun `the reader shows an error token`() {
        assertEquals(listOf("BEGIN_ARRAY:[", "ERROR:\"abc"), tokens("[\"abc", JsonTokenReader.Mode.SIGNIFICANT))
        assertEquals(listOf("ERROR:/* x"), tokens("/* x", JsonTokenReader.Mode.ALL))
    }

    private fun same(
        a: String,
        b: String,
        mode: JsonTokenReader.Mode = JsonTokenReader.Mode.SIGNIFICANT,
    ) = JsonTokenReader(a, 0, a.length, mode).sameAs(JsonTokenReader(b, 0, b.length, mode))

    @Test
    fun `readers compare by kind text and length`() {
        assertTrue(same("[1, 2]", "[ 1,2 ]"))
        assertFalse(same("[1, 2]", "[1, 3]"))
        assertFalse(same("[1, 2]", "[1, 22]"))
        assertFalse(same("[1, 2]", "[1, \"2\"]"))
        assertFalse(same("[1", "[1 2"))
        assertFalse(same("[1 2", "[1"))
        assertFalse(same("[1, 2, 3]", "[1, 2]"))
        assertFalse(same("[\"a", "[\"a"))
        val merged = JsonTokenReader.Mode.ALL_WITHOUT_COMMAS
        assertTrue(same("[1 /*a*/]", "[1 /*a*/]", merged))
        assertFalse(same("[1 /*a*/]", "[1 /*b*/]", merged))
        assertTrue(same("[1 // c\n, 2]", "[1, // c\n 2]", merged))
        assertFalse(same("[1 // c\n, 2]", "[1, 2 // c\n]", merged))
    }

    @Test
    fun `the minified anchor skips dropped comments and trailing commas`() {
        val text = "[1, /* hello */ 2,]"
        val minified = JsonTokenReader.Mode.MINIFIED
        assertEquals(CaretAnchor(3), JsonTokenReader.anchorOf(text, 0, text.indexOf("hello"), minified))
        assertEquals(CaretAnchor(4), JsonTokenReader.anchorOf(text, 0, text.indexOf("2") + 1, minified))
        assertEquals(CaretAnchor(4), JsonTokenReader.anchorOf(text, 0, text.length - 1, minified))
        assertEquals(CaretAnchor(1), JsonTokenReader.anchorOf(text, 0, 1, minified))
        assertEquals(CaretAnchor(0), JsonTokenReader.anchorOf(text, 0, 0, minified))
    }

    @Test
    fun `the anchor of a caret inside a string or a comment is that token and the offset in it`() {
        val text = "[\"a b\", /* c d */ 1 // e f\n]"
        val all = JsonTokenReader.Mode.ALL
        assertEquals(CaretAnchor(1, 2), JsonTokenReader.anchorOf(text, 0, text.indexOf(" b"), all))
        assertEquals(CaretAnchor(6, 4), JsonTokenReader.anchorOf(text, 0, text.indexOf(" d"), all))
        assertEquals(CaretAnchor(6, 5), JsonTokenReader.anchorOf(text, 0, text.indexOf("d */"), all))
        assertEquals(CaretAnchor(6, 8), JsonTokenReader.anchorOf(text, 0, text.indexOf("/* c d */") + 8, all))
        assertEquals(CaretAnchor(12), JsonTokenReader.anchorOf(text, 0, text.indexOf("/* c d */") + 9, all))
        assertEquals(
            CaretAnchor(1, 2),
            JsonTokenReader.anchorOf(text, 0, text.indexOf(" b"), JsonTokenReader.Mode.MINIFIED),
        )
    }

    @Test
    fun `the builder refuses past its limit for every kind of append`() {
        fun builder() = FormatBuilder(4).apply { append("abc") }
        builder().append('d')
        assertThrows(FormatBuilder.TooLarge::class.java) { builder().apply { append('d') }.append('e') }
        assertThrows(FormatBuilder.TooLarge::class.java) { builder().append("de") }
        builder().append("d")
        assertThrows(FormatBuilder.TooLarge::class.java) { builder().append("xxdef", 1, 4) }
        builder().append("xxdef", 1, 2)
        assertThrows(FormatBuilder.TooLarge::class.java) { builder().appendRepeated("de", 1) }
        assertThrows(FormatBuilder.TooLarge::class.java) { builder().appendRepeated("d", 2) }
        builder().appendRepeated("d", 1)
        assertEquals("abcd", builder().apply { append('d') }.toString())
        assertEquals(3, builder().length)
    }

    @Test
    fun `the builder counts a huge repeat without overflowing`() {
        assertThrows(FormatBuilder.TooLarge::class.java) { FormatBuilder().appendRepeated("abcd", Int.MAX_VALUE) }
    }

    @Test
    fun `a caret at the start of a blank first line goes to the first token`() {
        assertEquals(
            FormatOutcome.Changed(0, 6, "\n[1, 2]", 1),
            JsonFormat.reformat("\n[1,2]", JsonDialect.LINES, FormatIndent(false, 2), null, 0),
        )
        assertEquals(1, FormatCaret.after(0, 3, "\nab", 0) { CaretAnchor(0) })
    }

    @Test
    fun `the caret helpers count characters that are no whitespace`() {
        assertEquals(2, FormatCaret.nonWhitespace("a b c", 0, 3))
        assertEquals(2, FormatCaret.offsetOfNth("a b c", 1))
        assertEquals(5, FormatCaret.offsetOfNth("a b c", 3))
    }
}
