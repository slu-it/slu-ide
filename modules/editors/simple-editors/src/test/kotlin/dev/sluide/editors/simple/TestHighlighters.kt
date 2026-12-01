package dev.sluide.editors.simple

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters

/** The registry of all core and file-viewers languages, built the way Spring builds it, for tests that need one by id. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy { syntaxHighlighters("dev.sluide.editors.simple.highlight") }

    /** The highlighter of the language [id], which must exist. */
    fun of(id: String): SyntaxHighlighter = checkNotNull(registry.forLanguage(id)) { "no language $id" }
}
