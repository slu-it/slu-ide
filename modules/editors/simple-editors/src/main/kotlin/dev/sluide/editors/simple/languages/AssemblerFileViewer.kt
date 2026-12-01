package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows x86 assembler sources (`.asm`, `.s`) with syntax highlighting. */
@Component
class AssemblerFileViewer :
    CodeFileViewer(
        setOf("asm", "s"),
        RSyntaxHighlighter.assembler,
        CommentSyntax.SEMICOLON,
    )
