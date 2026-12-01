package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Caddy's configuration (`Caddyfile`, `Caddyfile.dev`, `.caddyfile`) with syntax highlighting. */
@Component
class CaddyfileFileViewer :
    CodeFileViewer(
        setOf("caddyfile"),
        RSyntaxHighlighter.caddyfile,
        CommentSyntax.HASH,
        names = setOf("caddyfile"),
        namePatterns = listOf(Regex("""caddyfile\..+""")),
    )
