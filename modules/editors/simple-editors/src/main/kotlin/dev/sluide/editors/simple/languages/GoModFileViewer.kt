package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Go module files (`go.mod`, `go.work`) with syntax highlighting. */
@Component
class GoModFileViewer :
    CodeFileViewer(
        emptySet(),
        RSyntaxHighlighter.goMod,
        CommentSyntax.LINE_SLASHES,
        names = setOf("go.mod", "go.work"),
    )
