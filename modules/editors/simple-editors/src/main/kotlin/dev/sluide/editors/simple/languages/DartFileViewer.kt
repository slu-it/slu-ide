package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Dart sources (`.dart`) with syntax highlighting. */
@Component
class DartFileViewer :
    CodeFileViewer(
        setOf("dart"),
        RSyntaxHighlighter.dart,
        CommentSyntax.SLASHES,
    )
