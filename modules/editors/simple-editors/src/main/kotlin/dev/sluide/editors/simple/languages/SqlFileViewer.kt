package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows SQL scripts (`.sql`) with syntax highlighting. */
@Component
class SqlFileViewer : CodeFileViewer(setOf("sql"), RSyntaxHighlighter.sql, CommentSyntax.SQL)
