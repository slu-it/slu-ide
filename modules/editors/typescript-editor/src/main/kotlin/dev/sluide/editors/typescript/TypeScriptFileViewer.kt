package dev.sluide.editors.typescript

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows TypeScript sources (`.ts`, `.mts`, `.cts`) read-only with syntax highlighting. */
@Component
class TypeScriptFileViewer :
    CodeFileViewer(setOf("ts", "mts", "cts"), CoreHighlighters.typeScript, CommentSyntax.SLASHES)
