package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Go sources (`.go`) with syntax highlighting. */
@Component
class GoFileViewer :
    CodeFileViewer(
        setOf("go"),
        RSyntaxHighlighter.go,
        CommentSyntax.SLASHES,
    )
