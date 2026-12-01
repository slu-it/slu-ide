package dev.sluide.fileviewers.languages

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows MDX documents (`.mdx`, Markdown with JSX) read-only with syntax highlighting. */
@Component
class MdxFileViewer(
    highlighters: SyntaxHighlighters,
) : CodeFileViewer(setOf("mdx"), checkNotNull(highlighters.forLanguage("mdx")), CommentSyntax.XML)
