package dev.sluide.editors.hcl

import dev.sluide.editors.core.SyntaxHighlighters
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertSame

/** The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` bean. */
class HclLanguagesTest {
    private val context =
        AnnotationConfigApplicationContext().apply {
            scan("dev.sluide.editors.core.highlight", "dev.sluide.editors.hcl")
            register(SyntaxHighlighters::class.java)
            refresh()
        }

    private val registry = context.getBean(SyntaxHighlighters::class.java)

    @AfterTest
    fun close() = context.close()

    @Test
    fun `fence names map to the HCL highlighter, aliases sharing the instance`() {
        for (name in listOf("hcl", "terraform", "tf", "tfvars")) {
            assertSame(HclHighlighter, registry.forLanguage(name), "fence name $name")
        }
    }
}
