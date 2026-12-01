package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows GitHub's `CODEOWNERS` with comments, pattern wildcards and owners (`@user`, `@org/team`, e-mails). */
@Component
class CodeownersFileViewer :
    CodeFileViewer(emptySet(), RSyntaxHighlighter.codeowners, CommentSyntax.HASH, names = setOf("codeowners"))
