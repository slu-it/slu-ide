package dev.sluide.fileviewers.highlight

import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import org.springframework.stereotype.Component

/** Azure Bicep, by its fence language and the alias of parameter files. */
@Component
internal class BicepHighlighters : LanguageHighlighters {
    override fun languages(): List<LanguageHighlighter> =
        listOf(LanguageHighlighter(setOf("bicep", "bicepparam"), BicepHighlighter))
}
