package dev.sluide.editors.bicep

import kotlin.test.Test
import kotlin.test.assertSame

/** The registry's fence names for Bicep, built by Spring from this module's `LanguageHighlighters` bean. */
class BicepLanguagesTest {
    @Test
    fun `the fence names bicep and bicepparam map to the Bicep highlighter`() {
        for (name in listOf("bicep", "bicepparam")) {
            assertSame(BicepHighlighter, TestHighlighters.registry.forLanguage(name), "fence name $name")
        }
    }
}
