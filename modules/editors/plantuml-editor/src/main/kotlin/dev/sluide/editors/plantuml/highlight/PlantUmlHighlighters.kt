package dev.sluide.editors.plantuml.highlight

import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import org.springframework.stereotype.Component

/** PlantUML, by its fence language and aliases. */
@Component
internal class PlantUmlHighlighters : LanguageHighlighters {
    override fun languages(): List<LanguageHighlighter> =
        listOf(LanguageHighlighter(setOf("plantuml", "puml"), PlantUmlLanguage.highlighter))
}
