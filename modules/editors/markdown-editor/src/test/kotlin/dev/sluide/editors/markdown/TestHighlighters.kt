package dev.sluide.editors.markdown

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.syntaxHighlighters

/** The registry of the core languages, Markdown and MDX, built the way Spring builds it, for this module's tests. */
internal object TestHighlighters {
    /**
     * The registry of the core languages and this module's [MarkdownHighlighters]. Only the highlighters are beans: the
     * viewers and the rendering need the fence registry, which these tests build.
     */
    val registry: SyntaxHighlighters by lazy { syntaxHighlighters(classes = listOf(MarkdownHighlighters::class.java)) }

    /** The registry as a lookup, for what renders fenced code. */
    val lookup: (String) -> SyntaxHighlighter? = { registry.forLanguage(it) }

    /** The highlighter of the language [id], which must exist. */
    fun of(id: String): SyntaxHighlighter = checkNotNull(registry.forLanguage(id)) { "no language $id" }
}
