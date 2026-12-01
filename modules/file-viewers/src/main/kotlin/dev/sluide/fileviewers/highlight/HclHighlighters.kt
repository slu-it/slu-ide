package dev.sluide.fileviewers.highlight

import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import org.springframework.stereotype.Component

/** HCL, also Terraform, by its fence language and aliases. */
@Component
internal class HclHighlighters : LanguageHighlighters {
    override fun languages(): List<LanguageHighlighter> =
        listOf(LanguageHighlighter(setOf("hcl", "terraform", "tf", "tfvars"), HclHighlighter))
}
