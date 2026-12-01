package dev.sluide.editors.typescript

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows TypeScript sources with JSX (`.tsx`) read-only with syntax highlighting. */
@Component
class TsxFileViewer : CodeFileViewer(setOf("tsx"), CoreHighlighters.typeScriptReact, CommentSyntax.SLASHES)
