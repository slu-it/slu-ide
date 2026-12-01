package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/**
 * Shows `.gitattributes` with comments, pattern wildcards and attributes highlighted. Matched by extension, so
 * `foo.gitattributes` opens here too.
 */
@Component
class GitattributesFileViewer :
    CodeFileViewer(setOf("gitattributes"), RSyntaxHighlighter.gitattributes, CommentSyntax.HASH)
