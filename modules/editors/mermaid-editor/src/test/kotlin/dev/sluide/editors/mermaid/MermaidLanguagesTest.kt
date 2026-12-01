package dev.sluide.editors.mermaid

import kotlin.test.Test
import kotlin.test.assertSame

/** The registry's fence names for Mermaid, built by Spring from this module's `LanguageHighlighters` bean. */
class MermaidLanguagesTest {
    @Test
    fun `the fence names mermaid and mmd map to the Mermaid highlighter`() {
        for (name in listOf("mermaid", "mmd")) {
            assertSame(MermaidLanguages.mermaid, TestHighlighters.registry.forLanguage(name), "fence name $name")
        }
    }
}
