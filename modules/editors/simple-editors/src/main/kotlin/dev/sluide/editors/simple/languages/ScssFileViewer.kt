package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows SCSS stylesheets (`.scss`) read-only with syntax highlighting. */
@Component
class ScssFileViewer : CodeFileViewer(setOf("scss"), RSyntaxHighlighter.scss, CommentSyntax.SLASHES)
