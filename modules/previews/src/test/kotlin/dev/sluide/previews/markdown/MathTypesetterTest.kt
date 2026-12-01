package dev.sluide.previews.markdown

import kotlin.test.Test
import kotlin.test.assertEquals

class MathTypesetterTest {
    @Test
    fun `what came in is kept, in order, and a formula KaTeX could not typeset stays null`() {
        assertEquals(listOf("<b>x</b>", null), typesetFormulas(2, """["<b>x</b>",null]"""))
    }

    @Test
    fun `formulas that did not come in are not typeset`() {
        assertEquals(listOf(null, null), typesetFormulas(2, null))
    }

    @Test
    fun `formulas after the ones that came in are not typeset`() {
        assertEquals(listOf("<b>x</b>", null, null), typesetFormulas(3, """["<b>x</b>"]"""))
    }

    @Test
    fun `an answer that is no JSON typesets nothing, a value that is no string is none`() {
        assertEquals(listOf(null), typesetFormulas(1, "[unclosed"))
        assertEquals(listOf(null, "<b>y</b>"), typesetFormulas(2, """[7,"<b>y</b>"]"""))
    }

    @Test
    fun `nothing to typeset returns at once, without an engine`() {
        // No FX toolkit runs in this unit test: starting an engine would fail.
        assertEquals(emptyList(), WebViewMathTypesetter().typeset(emptyList()))
    }
}
