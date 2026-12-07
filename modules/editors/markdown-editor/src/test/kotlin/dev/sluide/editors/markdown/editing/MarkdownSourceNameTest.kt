package dev.sluide.editors.markdown.editing

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class MarkdownSourceNameTest {
    @ParameterizedTest
    @ValueSource(strings = ["a.md", "A.MD", "notes.markdown", "page.Mdx", "x.y.md", ".md"])
    fun `Markdown names end in md, markdown or mdx in any case`(name: String) {
        assertTrue(isMarkdownSource(name), name)
    }

    @ParameterizedTest
    @ValueSource(strings = ["a.txt", "md", "a.mdd", "a.markdown.txt", "amd", ""])
    fun `other names are no Markdown`(name: String) {
        assertFalse(isMarkdownSource(name), name)
    }

    @org.junit.jupiter.api.Test
    fun `no name is no Markdown`() {
        assertEquals(false, isMarkdownSource(null))
    }
}
