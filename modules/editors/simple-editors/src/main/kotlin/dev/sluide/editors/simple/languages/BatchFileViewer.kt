package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Windows batch files (`.bat`, `.cmd`) with syntax highlighting. */
@Component
class BatchFileViewer :
    CodeFileViewer(
        setOf("bat", "cmd"),
        RSyntaxHighlighter.batch,
        CommentSyntax.REM,
    )
