package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Pascal and Delphi sources (`.pas`, `.dpr`, `.lpr`) with syntax highlighting. */
@Component
class PascalFileViewer :
    CodeFileViewer(
        setOf("pas", "dpr", "lpr"),
        RSyntaxHighlighter.pascal,
        CommentSyntax.PASCAL,
    )
