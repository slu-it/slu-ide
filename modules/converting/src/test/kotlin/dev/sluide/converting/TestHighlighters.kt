package dev.sluide.converting

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters

/** The registry of all languages, built the way Spring builds it, for what shows formats by language. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy { syntaxHighlighters("dev.sluide.editors.simple.highlight") }
}
