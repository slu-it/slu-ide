package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows D sources (`.d`) with syntax highlighting. */
@Component
class DFileViewer :
    CodeFileViewer(
        setOf("d"),
        RSyntaxHighlighter.d,
        CommentSyntax.SLASHES,
    )
