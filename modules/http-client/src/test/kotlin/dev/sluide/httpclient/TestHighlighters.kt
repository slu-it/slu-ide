package dev.sluide.httpclient

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters

/** The registry of all languages, built the way Spring builds it, for what looks languages up by id. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy { syntaxHighlighters("dev.sluide.editors.simple.highlight") }

    /** The registry as a lookup. */
    val lookup: (String) -> SyntaxHighlighter? = { registry.forLanguage(it) }
}
