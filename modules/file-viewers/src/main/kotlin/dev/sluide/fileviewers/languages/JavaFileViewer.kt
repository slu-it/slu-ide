package dev.sluide.fileviewers.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Java sources (`.java`) read-only with syntax highlighting. */
@Component
class JavaFileViewer : CodeFileViewer(setOf("java"), RSyntaxHighlighter.java, CommentSyntax.SLASHES)
