package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows PowerShell scripts and modules (`.ps1`, `.psm1`, `.psd1`, scripts with a `pwsh` shebang) with highlighting. */
@Component
class PowerShellFileViewer :
    CodeFileViewer(
        setOf("ps1", "psm1", "psd1"),
        RSyntaxHighlighter.powerShell,
        CommentSyntax.POWERSHELL,
        interpreters = setOf("pwsh"),
    )
