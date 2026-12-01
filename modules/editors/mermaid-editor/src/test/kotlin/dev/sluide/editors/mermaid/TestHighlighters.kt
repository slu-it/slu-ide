package dev.sluide.editors.mermaid

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters

/** The registry of the core languages and Mermaid. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy { syntaxHighlighters("dev.sluide.editors.mermaid") }
}
