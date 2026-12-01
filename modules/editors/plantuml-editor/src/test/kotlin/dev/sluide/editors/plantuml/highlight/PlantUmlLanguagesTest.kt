package dev.sluide.editors.plantuml.highlight

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters
import kotlin.test.Test
import kotlin.test.assertSame

/** The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` bean. */
class PlantUmlLanguagesTest {
    private val registry = syntaxHighlighters("dev.sluide.editors.plantuml.highlight")

    @Test
    fun `fence names map to the PlantUML highlighter, aliases sharing the instance`() {
        for (name in listOf("plantuml", "puml")) {
            assertSame(PlantUmlLanguage.highlighter, registry.forLanguage(name), "fence name $name")
        }
    }
}
