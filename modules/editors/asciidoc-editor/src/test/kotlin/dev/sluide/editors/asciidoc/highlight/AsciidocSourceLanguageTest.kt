package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.Highlighted
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals

/** The language of a source block comes from the block attribute line before it; the registry highlights it. */
class AsciidocSourceLanguageTest {
    /** A language highlighter that styles all of its text as a number and records what it was asked for. */
    private class Fake : (String) -> SyntaxHighlighter? {
        val asked = mutableListOf<String>()
        val texts = mutableListOf<String>()

        override fun invoke(language: String): SyntaxHighlighter? {
            asked += language
            if (language == "unknown") return null
            return SyntaxHighlighter { text ->
                texts += text
                listOf(HighlightSpan(0, text.length, TokenStyle.NUMBER))
            }
        }
    }

    @Test
    fun `a block of another language inside nested AsciiDoc blocks at the depth limit is still highlighted`() {
        lateinit var self: AsciidocHighlighter
        val fake = Fake()
        self = AsciidocHighlighter { if (it == "asciidoc") self else fake(it) }
        val text =
            "[source,asciidoc]\n----\n[source,asciidoc]\n-----\n[source,asciidoc]\n------\n" +
                "[source,java]\n-------\nint x;\n-------\n------\n-----\n----\n"
        Highlighted(text, self).assertExactly(TokenStyle.NUMBER, "int x;")
    }

    @Test
    fun `an underlined title ends the pending source language`() {
        val fake = Fake()
        val doc = adoc("[source,java]\nTitle\n-----\nint x;\n", fake)
        doc.assertExactly(TokenStyle.KEYWORD, "Title")
        doc.assertUnstyled("int x;")
        assertEquals(emptyList(), fake.texts)
    }

    @Test
    fun `a section title ends the pending source language`() {
        val fake = Fake()
        val doc = adoc("[source,java]\n== Title\nint x;\n", fake)
        doc.assertExactly(TokenStyle.KEYWORD, "== Title")
        doc.assertUnstyled("int x;")
        assertEquals(emptyList(), fake.texts)
    }

    @ParameterizedTest
    @CsvSource(
        "'[source,java]', java",
        "'[source, java]', java",
        "'[,java]', java",
        "'[source%linenums,java]', java",
        "'[source#id.role,java]', java",
        "'[source,java,linenums]', java",
        "'[plantuml]', plantuml",
        "'[mermaid]', mermaid",
        "'[plantuml,target=x,format=svg]', plantuml",
        "'[mermaid#id.role]', mermaid",
    )
    fun `the attribute line spellings name the language of the block`(
        line: String,
        language: String,
    ) {
        val fake = Fake()
        val doc = adoc("$line\n----\ncode\n----\n", fake)
        assertEquals(listOf(language), fake.asked)
        assertEquals(listOf("code"), fake.texts)
        doc.assertExactly(TokenStyle.NUMBER, "code")
    }

    @ParameterizedTest
    @ValueSource(
        strings =
            ["[source]", "[NOTE]", "[%header,cols=\"2*\"]", "[,x=y]", "[[id]]", "[#id.role]", "[sourcecode,java]"],
    )
    fun `an attribute line without a language asks for none and leaves the block a string`(line: String) {
        val fake = Fake()
        val doc = adoc("$line\n----\nbody\n----\n", fake)
        assertEquals(emptyList(), fake.asked)
        doc.assertExactly(TokenStyle.STRING, "body")
    }

    @Test
    fun `a block without an attribute line is a string`() {
        val fake = Fake()
        adoc("----\ncode\n----\n", fake).assertExactly(TokenStyle.STRING, "code")
        assertEquals(emptyList(), fake.asked)
    }

    @Test
    fun `a language the lookup does not know leaves the block a string`() {
        val fake = Fake()
        adoc("[source,unknown]\n----\ncode\n----\n", fake).assertExactly(TokenStyle.STRING, "code")
        assertEquals(listOf("unknown"), fake.asked)
    }

    @Test
    fun `the language holds across a block title, a comment and blank lines`() {
        val fake = Fake()
        val doc = adoc("[source,java]\n.Example\n\n// note\n\n----\ncode\n----\n", fake)
        assertEquals(listOf("java"), fake.asked)
        doc.assertExactly(TokenStyle.NUMBER, "code")
        doc.assertExactly(TokenStyle.ANNOTATION, ".Example")
    }

    @Test
    fun `the nearest attribute line decides`() {
        val fake = Fake()
        adoc("[source,java]\n[source,kotlin]\n----\ncode\n----\n", fake)
        assertEquals(listOf("kotlin"), fake.asked)
    }

    @Test
    fun `another attribute line between does not drop the language`() {
        val fake = Fake()
        adoc("[source,java]\n[%linenums]\n----\ncode\n----\n", fake)
        assertEquals(listOf("java"), fake.asked)
    }

    @Test
    fun `the language applies to one block only`() {
        val fake = Fake()
        val doc = adoc("[source,java]\n----\none\n----\n\n----\ntwo\n----\n", fake)
        assertEquals(listOf("java"), fake.asked)
        doc.assertExactly(TokenStyle.NUMBER, "one")
        doc.assertExactly(TokenStyle.STRING, "two")
    }

    @Test
    fun `the language applies to a literal block`() {
        val fake = Fake()
        adoc("[source,java]\n....\ncode\n....\n", fake).assertExactly(TokenStyle.NUMBER, "code")
    }

    @Test
    fun `an example block takes the language away from the blocks inside it`() {
        val fake = Fake()
        val doc = adoc("[source,java]\n====\n----\ncode\n----\n====\n", fake)
        doc.assertExactly(TokenStyle.STRING, "code")
        assertEquals(emptyList(), fake.asked)
    }

    @Test
    fun `a passthrough block is a string whatever the attribute line says`() {
        val fake = Fake()
        adoc("[source,java]\n++++\ncode\n++++\n", fake).assertExactly(TokenStyle.STRING, "code")
        assertEquals(emptyList(), fake.asked)
    }

    @Test
    fun `a table is no source block`() {
        val fake = Fake()
        adoc("[source,java]\n|===\ncode\n|===\n", fake).assertNoStyle(TokenStyle.NUMBER)
        assertEquals(emptyList(), fake.asked)
    }

    @Test
    fun `a backtick fence takes its own language`() {
        val fake = Fake()
        val doc = adoc("[source,java]\n```toml\ncode\n```\n", fake)
        assertEquals(listOf("toml"), fake.asked)
        doc.assertExactly(TokenStyle.NUMBER, "code")
    }

    @Test
    fun `a backtick fence without a language takes the one of the attribute line`() {
        val fake = Fake()
        adoc("[source,java]\n```\ncode\n```\n", fake).assertExactly(TokenStyle.NUMBER, "code")
        assertEquals(listOf("java"), fake.asked)
    }

    @Test
    fun `a backtick fence language in capitals is passed on in lower case`() {
        val fake = Fake()
        adoc("```Toml linenums\ncode\n```\n", fake)
        assertEquals(listOf("toml"), fake.asked)
    }

    @Test
    fun `the whole content goes to the language shifted to its place`() {
        val fake = Fake()
        val doc = adoc("intro\n\n[source,java]\n----\nline one\n\nline three\n----\nafter\n", fake)
        assertEquals(listOf("line one\n\nline three"), fake.texts)
        doc.assertExactly(TokenStyle.NUMBER, "line one\n\nline three")
        doc.assertUnstyled("after")
    }

    @Test
    fun `an unclosed block with a language runs to the end of the text`() {
        val fake = Fake()
        adoc("[source,java]\n----\nrest\n", fake).assertExactly(TokenStyle.NUMBER, "rest")
    }

    @Test
    fun `an empty block does not ask the language for spans`() {
        val fake = Fake()
        adoc("[source,java]\n----\n----\n", fake)
        assertEquals(emptyList(), fake.texts)
    }

    @Test
    fun `a source attribute line applies to the following paragraph up to a blank line`() {
        val fake = Fake()
        val doc = adoc("[source,java]\nint x = 1;\nint y = 2;\n\nplain *text*\n", fake)
        assertEquals(listOf("int x = 1;\nint y = 2;"), fake.texts)
        doc.assertExactly(TokenStyle.NUMBER, "int x = 1;\nint y = 2;")
        doc.assertUnstyled("plain ")
    }

    @Test
    fun `an indented line after a source attribute line starts the source paragraph`() {
        val fake = Fake()
        adoc("[source,java]\n  int x;\n\nplain\n", fake).assertExactly(TokenStyle.NUMBER, "  int x;")
        assertEquals(listOf("java"), fake.asked)
    }

    @Test
    fun `a source paragraph without a language is a string`() {
        val doc = adoc("[source]\nint x = 1;\n\nplain\n", Fake())
        doc.assertExactly(TokenStyle.STRING, "int x = 1;")
        doc.assertUnstyled("plain")
    }

    @Test
    fun `a source paragraph of an unknown language is a string`() {
        adoc("[source,unknown]\nint x;\n", Fake()).assertExactly(TokenStyle.STRING, "int x;")
    }

    @Test
    fun `a source paragraph does not take the following block's language`() {
        val fake = Fake()
        val doc = adoc("[source,java]\nint x;\n\n----\ncode\n----\n", fake)
        assertEquals(listOf("java"), fake.asked)
        doc.assertExactly(TokenStyle.STRING, "code")
    }

    private fun selfHighlighting(): AsciidocHighlighter {
        lateinit var self: AsciidocHighlighter
        self = AsciidocHighlighter { if (it == "asciidoc") self else null }
        return self
    }

    @Test
    fun `source blocks of AsciiDoc itself are highlighted as AsciiDoc`() {
        val doc = Highlighted("[source,asciidoc]\n----\n== Inner\n----\n", selfHighlighting())
        doc.assertExactly(TokenStyle.KEYWORD, "== Inner")
    }

    @Test
    fun `AsciiDoc inside AsciiDoc is highlighted only to a fixed depth`() {
        fun level(
            n: Int,
            inner: String,
        ) = "[source,asciidoc]\n${"-".repeat(n + 3)}\n== T$n\n$inner\n${"-".repeat(n + 3)}"
        val text = level(1, level(2, level(3, level(4, level(5, "== deep")))))
        val doc = Highlighted(text, selfHighlighting())
        doc.assertExactly(TokenStyle.KEYWORD, "== T1")
        doc.assertExactly(TokenStyle.KEYWORD, "== T2")
        doc.assertExactly(TokenStyle.KEYWORD, "== T3")
        doc.assertNoStyle(TokenStyle.TAG)
        assertEquals(setOf(TokenStyle.STRING), doc.stylesOf("== T4"))
    }
}
