package dev.sluide.fileviewers.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows JavaScript sources with JSX (`.jsx`) read-only with syntax highlighting. */
@Component
class JsxFileViewer : CodeFileViewer(setOf("jsx"), RSyntaxHighlighter.javaScriptReact, CommentSyntax.SLASHES)
