package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/**
 * Shows INI-like configuration files (`.cfg`, `.conf`, `.npmrc`, `.editorconfig`, `.gitconfig`, `.gitmodules`)
 * highlighted like INI files; lines are commented out with `#`, which these formats use rather than `;`.
 */
@Component
class ConfigFileViewer :
    CodeFileViewer(
        setOf("cfg", "conf", "npmrc", "editorconfig", "gitconfig", "gitmodules"),
        RSyntaxHighlighter.ini,
        CommentSyntax.HASH,
    )
