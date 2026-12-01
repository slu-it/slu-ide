package dev.sluide.previews.markdown

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.mermaidrendering.MermaidPreview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Mermaid diagrams (`.mmd`, `.mermaid`) as highlighted source beside the drawn diagram ([MermaidPreview]). */
@Component
class MermaidFileViewer(
    highlighters: SyntaxHighlighters,
) : PreviewFileViewer(
        setOf("mmd", "mermaid"),
        checkNotNull(highlighters.forLanguage("mermaid")),
        MermaidPreview,
        CommentSyntax.MERMAID,
    )
