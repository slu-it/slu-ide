package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows CSS stylesheets (`.css`) read-only with syntax highlighting. */
@Component
class CssFileViewer : CodeFileViewer(setOf("css"), RSyntaxHighlighter.css, CommentSyntax.CSS)
