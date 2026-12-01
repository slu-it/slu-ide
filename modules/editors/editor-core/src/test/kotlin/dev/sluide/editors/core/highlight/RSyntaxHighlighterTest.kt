package dev.sluide.editors.core.highlight

import dev.sluide.editors.core.TokenStyle
import org.fife.ui.rsyntaxtextarea.SyntaxConstants
import org.fife.ui.rsyntaxtextarea.TokenTypes
import kotlin.test.Test
import kotlin.test.assertEquals

/** Corrections of [RSyntaxHighlighter] that no configured language covers on its own. */
class RSyntaxHighlighterTest {
    @Test
    fun `a null token style leaves that token type unstyled`() {
        val java =
            RSyntaxHighlighter(
                SyntaxConstants.SYNTAX_STYLE_JAVA,
                tokenStyles = mapOf(TokenTypes.RESERVED_WORD to null),
            )
        val code = Highlighted("class A { int n = 1; }", java)

        assertEquals(emptySet(), code.stylesOf("class"))
        assertEquals(setOf(TokenStyle.TYPE), code.stylesOf("int"))
        assertEquals(setOf(TokenStyle.NUMBER), code.stylesOf("1"))
    }

    @Test
    fun `lexer masks hide text from the lexer without moving the rest`() {
        val java =
            RSyntaxHighlighter(
                SyntaxConstants.SYNTAX_STYLE_JAVA,
                lexerMasks = listOf(Regex("""'(?=a)""")),
                lineRules = listOf(Regex("""(?<type>'a)""")),
            )
        // Unmasked, the quote starts a character literal that reaches over `class` to the next quote.
        val code = Highlighted("int 'a class 'b' + 1;", java)

        assertEquals(setOf(TokenStyle.KEYWORD), code.stylesOf("class"))
        assertEquals(setOf(TokenStyle.TYPE), code.stylesOf("'a"), "line rules still see the original text")
        assertEquals(setOf(TokenStyle.STRING), code.stylesOf("'b'"))
        assertEquals(setOf(TokenStyle.NUMBER), code.stylesOf("1"), "offsets are unchanged")
    }

    @Test
    fun `a rule in stringStyles splits a string, other rules and comments stay clear`() {
        val java =
            RSyntaxHighlighter(
                SyntaxConstants.SYNTAX_STYLE_JAVA,
                lineRules = listOf(Regex("""(?<annotation>@\w+)"""), Regex("""(?<keyword>\bbee\b)""")),
                stringStyles = setOf(TokenStyle.ANNOTATION),
            )
        val code = Highlighted("String s = \"a @x bee\"; // @y bee\nint n; @z bee", java)

        code.assertExactly(TokenStyle.ANNOTATION, "@x")
        assertEquals(setOf(TokenStyle.STRING), code.stylesOf("\"a "))
        assertEquals(setOf(TokenStyle.STRING), code.stylesOf(" bee\""))
        assertEquals(setOf(TokenStyle.COMMENT), code.stylesOf("// @y bee"))
        code.assertExactly(TokenStyle.ANNOTATION, "@z")
        code.assertExactly(TokenStyle.KEYWORD, "bee", occurrence = 2)
        code.assertWellFormed()
    }
}
