package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Perl sources (`.pl`, `.pm`, scripts with a `perl` shebang) with syntax highlighting. */
@Component
class PerlFileViewer :
    CodeFileViewer(
        setOf("pl", "pm"),
        RSyntaxHighlighter.perl,
        CommentSyntax.HASH,
        interpreters = setOf("perl"),
    )
