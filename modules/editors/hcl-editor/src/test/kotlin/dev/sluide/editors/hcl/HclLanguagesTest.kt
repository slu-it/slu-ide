package dev.sluide.editors.hcl

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters
import kotlin.test.Test
import kotlin.test.assertSame

/** The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` bean. */
class HclLanguagesTest {
    private val registry = syntaxHighlighters("dev.sluide.editors.hcl")

    @Test
    fun `fence names map to the HCL highlighter, aliases sharing the instance`() {
        for (name in listOf("hcl", "terraform", "tf", "tfvars")) {
            assertSame(HclHighlighter, registry.forLanguage(name), "fence name $name")
        }
    }
}
