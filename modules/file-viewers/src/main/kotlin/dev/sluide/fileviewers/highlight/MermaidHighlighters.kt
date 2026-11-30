package dev.sluide.fileviewers.highlight

import dev.sluide.fileviewers.LanguageHighlighter
import dev.sluide.fileviewers.LanguageHighlighters
import org.springframework.stereotype.Component

/** Mermaid, by its fence language and aliases. */
@Component
internal class MermaidHighlighters : LanguageHighlighters {
    override fun languages(): List<LanguageHighlighter> =
        listOf(LanguageHighlighter(setOf("mermaid", "mmd"), MarkupLanguages.mermaid))
}
