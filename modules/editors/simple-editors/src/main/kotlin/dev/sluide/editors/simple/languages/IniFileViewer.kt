package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows INI files (`.ini`) with syntax highlighting; lines are commented out with `;`. */
@Component
class IniFileViewer : CodeFileViewer(setOf("ini"), RSyntaxHighlighter.ini, CommentSyntax.SEMICOLON)
