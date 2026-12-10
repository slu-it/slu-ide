package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import dev.sluide.editors.core.SyntaxHighlighters
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component

/**
 * AsciiDoc, by its fence names `asciidoc` and `adoc`. The source blocks of a document are highlighted by
 * [SyntaxHighlighters], so a block may be in any module's language, PlantUML and Mermaid included.
 */
@Component
internal class AsciidocHighlighters(
    provider: ObjectProvider<SyntaxHighlighters>,
) : LanguageHighlighters {
    /** Fetched on the first source block: the registry is built from this bean among others. */
    private val registry by lazy { provider.getObject() }

    private val asciidoc = AsciidocHighlighter { registry.forLanguage(it) }

    override fun languages(): List<LanguageHighlighter> =
        listOf(LanguageHighlighter(setOf("asciidoc", "adoc"), asciidoc))
}
