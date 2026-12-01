package dev.sluide.editors.kql

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters
import kotlin.test.Test
import kotlin.test.assertSame

/** The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` bean. */
class KqlLanguagesTest {
    private val registry = syntaxHighlighters("dev.sluide.editors.kql")

    @Test
    fun `fence names map to the KQL highlighter, aliases sharing the instance`() {
        for (name in listOf("kql", "kusto", "csl")) {
            assertSame(KqlHighlighter, registry.forLanguage(name), "fence name $name")
        }
    }
}
