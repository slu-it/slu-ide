package dev.sluide.editors.asciidoc.highlight

import dev.sluide.editors.core.HighlightSpan
import dev.sluide.editors.core.SyntaxHighlighter

/** Highlights AsciiDoc; the source blocks of other languages are highlighted by [languages]. */
internal class AsciidocHighlighter(
    private val languages: (String) -> SyntaxHighlighter?,
) : SyntaxHighlighter {
    override fun highlight(text: String): List<HighlightSpan> = emptyList()
}
