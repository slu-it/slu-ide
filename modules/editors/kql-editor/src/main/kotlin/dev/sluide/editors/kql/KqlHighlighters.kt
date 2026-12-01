package dev.sluide.editors.kql

import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import org.springframework.stereotype.Component

/** Kusto Query Language, by its fence language and aliases. */
@Component
internal class KqlHighlighters : LanguageHighlighters {
    override fun languages(): List<LanguageHighlighter> =
        listOf(LanguageHighlighter(setOf("kql", "kusto", "csl"), KqlHighlighter))
}
