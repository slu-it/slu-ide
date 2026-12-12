package dev.sluide.editors.toml

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters
import kotlin.test.Test
import kotlin.test.assertSame

/** The [SyntaxHighlighters] built by Spring from this module's `LanguageHighlighters` bean. */
class TomlLanguagesTest {
    private val registry = syntaxHighlighters("dev.sluide.editors.toml")

    @Test
    fun `the fence name toml maps to the TOML highlighter`() {
        assertSame(CoreHighlighters.toml, registry.forLanguage("toml"))
    }
}
