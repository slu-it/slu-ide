package dev.sluide.editors.toml

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.LanguageHighlighter
import dev.sluide.editors.core.LanguageHighlighters
import org.springframework.stereotype.Component

/** TOML, by its fence language. */
@Component
internal class TomlHighlighters : LanguageHighlighters {
    override fun languages(): List<LanguageHighlighter> =
        listOf(LanguageHighlighter(setOf("toml"), CoreHighlighters.toml))
}
