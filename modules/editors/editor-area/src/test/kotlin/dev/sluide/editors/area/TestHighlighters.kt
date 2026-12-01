package dev.sluide.editors.area

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters

/** The registry of all languages, built the way Spring builds it, for the viewers under test. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy { syntaxHighlighters("dev.sluide.editors.simple.highlight") }
}
