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
