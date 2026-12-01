package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows document type definitions (`.dtd`, `.ent`) with syntax highlighting. */
@Component
class DtdFileViewer :
    CodeFileViewer(
        setOf("dtd", "ent"),
        RSyntaxHighlighter.dtd,
        CommentSyntax.XML,
    )
