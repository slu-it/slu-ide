package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Lisp, Emacs Lisp, Scheme and Racket sources (`.lisp`, `.lsp`, `.el`, `.scm`, `.ss`, `.rkt`) highlighted. */
@Component
class LispFileViewer :
    CodeFileViewer(
        setOf("lisp", "lsp", "el", "scm", "ss", "rkt"),
        RSyntaxHighlighter.lisp,
        CommentSyntax.SEMICOLON,
    )
