package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows C sources (`.c`) with syntax highlighting. */
@Component
class CFileViewer :
    CodeFileViewer(
        setOf("c"),
        RSyntaxHighlighter.c,
        CommentSyntax.SLASHES,
    )
