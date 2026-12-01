package dev.sluide.editors.core

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax

/**
 * Python sources for the tests of modules that cannot use python-editor's `PythonFileViewer`: set up like it (same
 * extensions, highlighter, comment syntax and interpreters).
 */
class PythonSampleViewer :
    CodeFileViewer(
        setOf("py", "pyw", "pyi"),
        CoreHighlighters.python,
        CommentSyntax.HASH,
        interpreters = setOf("python", "python3"),
    )
