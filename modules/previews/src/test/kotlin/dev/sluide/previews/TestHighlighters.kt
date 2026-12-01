package dev.sluide.previews

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters

/** The registry of all languages, built the way Spring builds it, for viewers and renderers under test. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy { syntaxHighlighters("dev.sluide.fileviewers.highlight") }

    /** The registry as a lookup, for what renders fenced code. */
    val lookup: (String) -> SyntaxHighlighter? = { registry.forLanguage(it) }
}
