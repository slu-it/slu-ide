package dev.sluide.editors.python

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Python sources (`.py`, `.pyw`, `.pyi`, scripts with a `python`/`python3` shebang) with syntax highlighting. */
@Component
class PythonFileViewer :
    CodeFileViewer(
        setOf("py", "pyw", "pyi"),
        CoreHighlighters.python,
        CommentSyntax.HASH,
        interpreters = setOf("python", "python3"),
    )
