package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows VHDL sources (`.vhd`, `.vhdl`) with syntax highlighting. */
@Component
class VhdlFileViewer :
    CodeFileViewer(
        setOf("vhd", "vhdl"),
        RSyntaxHighlighter.vhdl,
        CommentSyntax.DOUBLE_DASH,
    )
