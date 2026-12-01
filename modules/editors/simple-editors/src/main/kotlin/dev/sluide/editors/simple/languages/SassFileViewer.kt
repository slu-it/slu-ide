package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Sass stylesheets in the indented syntax (`.sass`) read-only with syntax highlighting. */
@Component
class SassFileViewer : CodeFileViewer(setOf("sass"), RSyntaxHighlighter.sass, CommentSyntax.SLASHES)
