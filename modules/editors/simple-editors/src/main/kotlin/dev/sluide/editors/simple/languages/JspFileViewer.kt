package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows JavaServer Pages and their tag files (`.jsp`, `.jspf`, `.tag`) with syntax highlighting. */
@Component
class JspFileViewer :
    CodeFileViewer(
        setOf("jsp", "jspf", "tag"),
        RSyntaxHighlighter.jsp,
        CommentSyntax.JSP,
    )
