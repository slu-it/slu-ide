package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Visual Basic sources and scripts (`.vb`, `.vbs`) with syntax highlighting. */
@Component
class VisualBasicFileViewer :
    CodeFileViewer(
        setOf("vb", "vbs"),
        RSyntaxHighlighter.visualBasic,
        CommentSyntax.APOSTROPHE,
    )
