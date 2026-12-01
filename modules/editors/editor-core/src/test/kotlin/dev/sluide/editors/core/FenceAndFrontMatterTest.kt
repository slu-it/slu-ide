package dev.sluide.editors.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The functions for code that renders Markdown and needs no registry for them. */
class FenceAndFrontMatterTest {
    @Test
    fun `the language of a fence is its info string's first word, lower case`() {
        assertEquals("ts", fenceLanguage(" TS title=\"x\""))
        assertEquals("", fenceLanguage(""))
    }

    @Test
    fun `the registry's fence language is the same`() {
        assertEquals("ts", SyntaxHighlighters(emptyList()).fenceLanguage(" TS title=\"x\""))
    }

    @Test
    fun `front matter at the start of a text is found`() {
        val text = "---\ntitle: x\n---\n# Heading\n"

        assertEquals(FrontMatter("yaml", 4, 13, 17), frontMatter(text))
    }

    @Test
    fun `a text without front matter has none`() {
        assertNull(frontMatter("# Heading\n---\ntext\n---\n"))
    }
}
