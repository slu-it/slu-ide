package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows C# sources (`.cs`, `.csx`, `.cake`) with syntax highlighting. */
@Component
class CSharpFileViewer :
    CodeFileViewer(
        setOf("cs", "csx", "cake"),
        RSyntaxHighlighter.csharp,
        CommentSyntax.SLASHES,
    )
