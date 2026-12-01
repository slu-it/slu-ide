package dev.sluide.fileviewers.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows TypeScript sources (`.ts`, `.mts`, `.cts`) read-only with syntax highlighting. */
@Component
class TypeScriptFileViewer :
    CodeFileViewer(setOf("ts", "mts", "cts"), RSyntaxHighlighter.typeScript, CommentSyntax.SLASHES)
