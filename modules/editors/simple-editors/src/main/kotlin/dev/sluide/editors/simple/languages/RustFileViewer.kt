package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Rust sources (`.rs`) with syntax highlighting. */
@Component
class RustFileViewer :
    CodeFileViewer(
        setOf("rs"),
        RSyntaxHighlighter.rust,
        CommentSyntax.SLASHES,
    )
