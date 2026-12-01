package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Handlebars and Mustache templates (`.hbs`, `.handlebars`, `.mustache`) with syntax highlighting. */
@Component
class HandlebarsFileViewer :
    CodeFileViewer(
        setOf("hbs", "handlebars", "mustache"),
        RSyntaxHighlighter.handlebars,
        CommentSyntax.HANDLEBARS,
    )
