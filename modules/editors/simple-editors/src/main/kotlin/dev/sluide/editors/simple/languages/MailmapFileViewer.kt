package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Git's `.mailmap` with comments and `<e-mail>` addresses highlighted. */
@Component
class MailmapFileViewer :
    CodeFileViewer(emptySet(), RSyntaxHighlighter.mailmap, CommentSyntax.HASH, names = setOf(".mailmap"))
