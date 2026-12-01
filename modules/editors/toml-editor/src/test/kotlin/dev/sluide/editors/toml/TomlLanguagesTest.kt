package dev.sluide.editors.toml

import dev.sluide.editors.core.SyntaxHighlighters
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertSame

/** The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` bean. */
class TomlLanguagesTest {
    private val context =
        AnnotationConfigApplicationContext().apply {
            scan("dev.sluide.editors.core.highlight", "dev.sluide.editors.toml")
            register(SyntaxHighlighters::class.java)
            refresh()
        }

    private val registry = context.getBean(SyntaxHighlighters::class.java)

    @AfterTest
    fun close() = context.close()

    @Test
    fun `the fence name toml maps to the TOML highlighter`() {
        assertSame(TomlHighlighter, registry.forLanguage("toml"))
    }
}
