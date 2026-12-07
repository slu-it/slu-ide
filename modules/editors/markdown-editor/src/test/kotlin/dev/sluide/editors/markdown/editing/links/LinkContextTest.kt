package dev.sluide.editors.markdown.editing.links

import dev.sluide.editors.markdown.editing.parseMarked
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LinkContextTest {
    private fun context(marked: String): LinkContext? {
        val (text, selection) = parseMarked(marked)
        return linkContext(text, selection.start)
    }

    private fun anchorOf(marked: String) = parseMarked(marked).selection.start

    @Test
    fun `right behind the opening parenthesis the path is empty and the anchor is the caret`() {
        val found = assertNotNull(context("see [a](‸"))
        assertEquals("", found.path)
        assertNull(found.fragment)
        assertEquals(false, found.bracketed)
        assertEquals(8, found.anchor)
    }

    @Test
    fun `an image destination counts as a link destination`() {
        assertEquals("", assertNotNull(context("![a](‸")).path)
    }

    @Test
    fun `the anchor is behind the last slash of the typed path`() {
        val found = assertNotNull(context("[a](docs/gu‸"))
        assertEquals("docs/gu", found.path)
        assertEquals(9, found.anchor)
        assertEquals(4 + "docs/".length, assertNotNull(context("[a](docs/‸")).anchor)
        assertEquals(4, assertNotNull(context("[a](gu‸")).anchor)
    }

    @Test
    fun `a destination in angle brackets may have spaces`() {
        val found = assertNotNull(context("[a](<my fo‸"))
        assertEquals(true, found.bracketed)
        assertEquals("my fo", found.path)
        assertEquals(5, found.anchor)
        assertEquals("sub folder/x", assertNotNull(context("[a](<sub folder/x‸")).path)
    }

    @Test
    fun `behind a hash the fragment is completed`() {
        val own = assertNotNull(context("[a](#intro‸"))
        assertEquals("", own.path)
        assertEquals("intro", own.fragment)
        assertEquals(5, own.anchor)
        val other = assertNotNull(context("[a](x/other.md#se‸"))
        assertEquals("x/other.md", other.path)
        assertEquals("se", other.fragment)
        assertEquals(anchorOf("[a](x/other.md#‸"), other.anchor)
        assertEquals("", assertNotNull(context("[a](x.md#‸")).fragment)
    }

    @Test
    fun `the nearest opening wins when a line has several links`() {
        val found = assertNotNull(context("[a](done.md) and [b](new/‸"))
        assertEquals("new/", found.path)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "no link here ‸",
            "[a](done.md)‸",
            "[a](done.md) tail ‸",
            "[a](my fo‸",
            "[a](<done> x‸",
            "[a](a<b‸",
            "[a](http://example.org/x‸",
            "[a](mailto:x‸",
            "[a](dir\\sub‸",
            "[a]‸(x)",
        ],
    )
    fun `outside a destination there is no context`(marked: String) {
        assertNull(context(marked), marked)
    }

    @Test
    fun `the opening must be on the caret's line`() {
        assertNull(context("[a](x\n‸"))
        assertNull(context("[a](\ntext‸"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["`[a](do‸`", "``a ` [a](do‸ ``", "`x` `[a](do‸ y`"])
    fun `inside an inline code span there is no context`(marked: String) {
        assertNull(context(marked), marked)
    }

    @ParameterizedTest
    @ValueSource(strings = ["`[a](do‸", "x `[a](` y [b](do‸", "``a` [a](do‸"])
    fun `a backtick run without its closing run is no code span`(marked: String) {
        assertNotNull(context(marked), marked)
    }

    @Test
    fun `inside fenced code there is no context, after it there is`() {
        assertNull(context("```\n[a](do‸\n```"))
        assertNull(context("~~~kotlin\ntext\n[a](do‸"))
        assertNull(context("  ```\n[a](do‸"))
        assertNotNull(context("```\ncode\n```\n[a](do‸"))
        assertNotNull(context("~~~\ncode\n~~~~\n[a](do‸"))
        // a tilde fence is not closed by backticks, nor a longer fence by a shorter one
        assertNull(context("~~~\n```\n[a](do‸"))
        assertNull(context("````\n```\n[a](do‸"))
        assertNotNull(context("``` not a fence ``` [a](do‸"))
    }

    @Test
    fun `a fence behind quote or list markers hides the lines in it too`() {
        assertNull(context("> ```\n> [a](do‸"))
        assertNull(context("- ```\n  [a](do‸"))
        assertNull(context("> - ~~~\n>   [a](do‸"))
        assertNotNull(context("> ```\n> code\n> ```\n> [a](do‸"))
    }

    @Test
    fun `a closing fence line has no other text`() {
        assertNull(context("```\ncode\n``` trailing\n[a](do‸"))
        assertNotNull(context("```\ncode\n   ```\n[a](do‸"))
        assertNotNull(context("```\ncode\n```   \n[a](do‸"))
    }

    @Test
    fun `the opening is found from the very start of the line and the document`() {
        val found = assertNotNull(context("](‸"))
        assertEquals(2, found.anchor)
        assertEquals("x", assertNotNull(context("](x‸")).path)
        assertEquals("x", assertNotNull(context("a\n](x‸")).path)
        assertEquals("s", assertNotNull(context("[a](<x.md#s‸")).fragment)
    }

    @Test
    fun `code spans before the opening or after the caret decide only by the opening`() {
        assertNotNull(context("[a](<c:x‸"))
        assertNotNull(context("[a](x`y`‸"))
        assertNotNull(context("[a](b‸ `x` "))
        assertNull(context("``](‸``"))
        assertNotNull(context("`a`](x‸`b`"))
    }

    @Test
    fun `a backtick fence's info string has no backtick, a tilde fence's may`() {
        assertNotNull(context("```a`b\n[a](‸"))
        assertNull(context("~~~a`b\n[a](‸"))
    }
}
