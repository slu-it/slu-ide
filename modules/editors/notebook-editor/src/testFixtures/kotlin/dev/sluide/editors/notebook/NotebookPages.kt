package dev.sluide.editors.notebook

import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.preview.MarkdownSession
import java.nio.file.Path

/**
 * The page of the notebook [text] (a file in [folder]) as [NotebookRenderer] builds it with the Markdown [session] and
 * the languages of [highlighters], for tests of other modules that check a notebook with the real Markdown.
 */
fun testNotebookPage(
    text: String,
    folder: Path,
    highlighters: SyntaxHighlighters,
    session: MarkdownSession?,
    dark: Boolean = false,
): String = NotebookRenderer.render(text, folder, highlighters::forLanguage, dark, session)

/**
 * The page of the notebook [text] (a file in [folder]) that a view of this viewer builds, with the viewer's own Markdown
 * bean, for the wiring test of the Spring context; the view's session is closed again.
 */
fun NotebookFileViewer.testPage(
    text: String,
    folder: Path,
    dark: Boolean = false,
): String {
    val preview = newPreview() as NotebookPreview
    try {
        return preview.page(text, folder, dark)
    } finally {
        preview.detach()
    }
}
