package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Protocol Buffers definitions (`.proto`) with syntax highlighting. */
@Component
class ProtobufFileViewer :
    CodeFileViewer(
        setOf("proto"),
        RSyntaxHighlighter.protobuf,
        CommentSyntax.SLASHES,
    )
