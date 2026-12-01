package dev.sluide.editors.typescript

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/**
 * Shows JavaScript sources (`.js`, `.mjs`, `.cjs`, scripts with a `node`, `deno` or `bun` shebang) with syntax
 * highlighting.
 */
@Component
class JavaScriptFileViewer :
    CodeFileViewer(
        setOf("js", "mjs", "cjs"),
        CoreHighlighters.javaScript,
        CommentSyntax.SLASHES,
        interpreters = setOf("node", "deno", "bun"),
    )
