package dev.sluide.editors.typescript

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows JavaScript sources with JSX (`.jsx`) read-only with syntax highlighting. */
@Component
class JsxFileViewer : CodeFileViewer(setOf("jsx"), CoreHighlighters.javaScriptReact, CommentSyntax.SLASHES)
