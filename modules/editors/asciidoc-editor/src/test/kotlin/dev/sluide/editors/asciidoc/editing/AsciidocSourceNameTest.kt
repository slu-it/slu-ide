package dev.sluide.editors.asciidoc.editing

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class AsciidocSourceNameTest {
    @ParameterizedTest
    @ValueSource(strings = ["a.adoc", "A.ADOC", "notes.asciidoc", "page.AsciiDoc", "x.y.adoc", ".adoc"])
    fun `AsciiDoc names end in adoc or asciidoc in any case`(name: String) {
        assertTrue(isAsciidocSource(name), name)
    }

    @ParameterizedTest
    @ValueSource(strings = ["a.txt", "adoc", "a.adocx", "a.adoc.txt", "aadoc", "", "a.asc", "a.adoc.sluenc"])
    fun `other names are no AsciiDoc`(name: String) {
        assertFalse(isAsciidocSource(name), name)
    }

    @ParameterizedTest
    @ValueSource(strings = ["a.md", "a.markdown", "a.mdx", "A.MD"])
    fun `Markdown names are no AsciiDoc, so the two extensions never both apply`(name: String) {
        assertFalse(isAsciidocSource(name), name)
    }

    @Test
    fun `no name is no AsciiDoc`() {
        assertEquals(false, isAsciidocSource(null))
    }
}
