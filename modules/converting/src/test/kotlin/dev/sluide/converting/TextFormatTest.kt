package dev.sluide.converting

import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.TokenStyle
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame

class TextFormatTest {
    private val json = SyntaxHighlighter { listOf(HighlightSpan(0, it.length, TokenStyle.PROPERTY)) }
    private val own = SyntaxHighlighter { emptyList() }
    private val lookup: (String) -> SyntaxHighlighter? = { if (it == "json") json else null }

    private fun format(
        language: String?,
        highlighter: SyntaxHighlighter? = null,
    ) = object : TextFormat {
        override val id = "x"
        override val name = "X"
        override val language = language
        override val extensions = listOf("x")
        override val highlighter = highlighter
    }

    @Test
    fun `a format is highlighted as its language`() {
        assertSame(json, format("json").highlighterIn(lookup))
    }

    @Test
    fun `a format's own highlighter wins over its language`() {
        assertSame(own, format("json", own).highlighterIn(lookup))
    }

    @Test
    fun `a format without a language or with an unknown one is plain text`() {
        assertNull(format(null).highlighterIn(lookup))
        assertNull(format("cobol").highlighterIn(lookup))
    }
}
