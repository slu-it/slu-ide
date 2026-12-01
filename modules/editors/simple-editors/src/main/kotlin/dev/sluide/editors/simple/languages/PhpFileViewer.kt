package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows PHP sources (`.php`, `.phtml`, scripts with a `php` shebang) with syntax highlighting. */
@Component
class PhpFileViewer :
    CodeFileViewer(
        setOf("php", "phtml"),
        RSyntaxHighlighter.php,
        CommentSyntax.SLASHES,
        interpreters = setOf("php"),
    )
