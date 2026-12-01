package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Apache `.htaccess` files, and files like `site.htaccess`, with syntax highlighting. */
@Component
class HtaccessFileViewer :
    CodeFileViewer(
        setOf("htaccess"),
        RSyntaxHighlighter.htaccess,
        CommentSyntax.HASH,
    )
