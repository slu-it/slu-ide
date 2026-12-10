package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.Highlighted
import dev.sluide.editors.core.syntaxHighlighters
import org.springframework.beans.factory.ObjectProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/** The `LanguageHighlighters` bean of the module and the registry that Spring builds from it. */
class AsciidocHighlightersTest {
    private val numbers = SyntaxHighlighter { listOf(HighlightSpan(0, it.length, TokenStyle.NUMBER)) }

    private fun registryWith(language: String) =
        SyntaxHighlighters(listOf(LanguageHighlighters { listOf(LanguageHighlighter(setOf(language), numbers)) }))

    /** A provider that counts how often it is asked for the registry. */
    private class CountingProvider(
        private val registry: SyntaxHighlighters,
    ) : ObjectProvider<SyntaxHighlighters> {
        var asked = 0

        override fun getObject(): SyntaxHighlighters {
            asked++
            return registry
        }

        override fun getObject(vararg args: Any?) = getObject()

        override fun getIfAvailable() = getObject()

        override fun getIfUnique() = getObject()
    }

    @Test
    fun `the bean registers the AsciiDoc highlighter under exactly asciidoc and adoc`() {
        val languages = AsciidocHighlighters(CountingProvider(registryWith("x"))).languages()
        assertEquals(listOf(setOf("asciidoc", "adoc")), languages.map { it.ids })
    }

    @Test
    fun `the registry finds the same highlighter by both names`() {
        val registry = syntaxHighlighters("dev.sluide.editors.asciidoc.highlight")
        val byName = assertNotNull(registry.forLanguage("asciidoc"))
        assertSame(byName, registry.forLanguage("adoc"))
    }

    @Test
    fun `a source block is highlighted by the language the registry has for its name`() {
        val provider = CountingProvider(registryWith("x"))
        val highlighter = AsciidocHighlighters(provider).languages().single().highlighter
        Highlighted("[source,x]\n----\ncode\n----\n", highlighter).assertExactly(TokenStyle.NUMBER, "code")
    }

    @Test
    fun `the registry is asked for only when a source block needs it, and once`() {
        val provider = CountingProvider(registryWith("x"))
        val highlighter = AsciidocHighlighters(provider).languages().single().highlighter
        highlighter.highlight("plain *text*\n\n----\nno language\n----\n")
        assertEquals(0, provider.asked)
        highlighter.highlight("[source,x]\n----\none\n----\n\n[source,x]\n----\ntwo\n----\n")
        assertEquals(1, provider.asked)
    }

    @Test
    fun `a source block of the registry's AsciiDoc is highlighted as AsciiDoc`() {
        val registry = syntaxHighlighters("dev.sluide.editors.asciidoc.highlight")
        val doc = Highlighted("[source,adoc]\n----\n== Inner\n----\n", registry.forLanguage("asciidoc")!!)
        doc.assertExactly(TokenStyle.KEYWORD, "== Inner")
    }
}
