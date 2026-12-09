package dev.sluide.dockersandbox.ask

import dev.sluide.dockersandbox.AskClaude
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import java.nio.file.Path

/**
 * Adds the submenu "Ask Claude" with "Explain Selection" (or "Explain File" without a selection) to the context menu
 * of code editors, once `sbx` was found (asked each time the menu opens). Confidential editors get nothing. Plain-text,
 * Markdown and AsciiDoc files are asked about as text, everything else as code.
 */
internal class AskClaudeExtension(
    private val askClaude: AskClaude,
) : CodeEditorExtension {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? {
        editor.addContextMenuItems { _ -> menuItems(editor) }
        return null
    }

    private fun menuItems(editor: ExtensibleCodeEditor): List<MenuItem> {
        if (!askClaude.available()) return emptyList()
        val folder = editor.host.projectFolder
        val selection = editor.selection
        val source =
            explainSource(
                editor.file.value,
                folder,
                editor.dirty.value,
                editor.text,
                selection.start,
                selection.end,
                prose = editor.plainText || isProse(editor.file.value),
            )
        val label = if (selection.length > 0) "Explain Selection" else "Explain File"
        val reason =
            askClaude.problem(folder)
                ?: if (carriedLength(source) > MAX_PROMPT_TEXT) "larger than 100 KiB" else null
        val item =
            MenuItem(if (reason == null) label else "$label ($reason)").apply {
                isDisable = reason != null
                setOnAction { askClaude.ask(ExplainPrompt.of(source), folder) }
            }
        return listOf(Menu("Ask Claude", null, item))
    }

    /**
     * Markdown is prose too, as for Read Aloud (ADR 0128), and so is AsciiDoc, although Read Aloud does not offer it
     * yet: by the name, `.md`, `.markdown`, `.adoc` or `.asciidoc` in any case. Without a file the prompt is about
     * text anyway.
     */
    private fun isProse(file: Path?): Boolean {
        // No file gives "null", which is no prose name.
        val name = file?.fileName.toString().lowercase()
        return listOf(".md", ".markdown", ".adoc", ".asciidoc").any(name::endsWith)
    }

    /** The length of the text the prompt would carry; a reference to a saved file carries none. */
    private fun carriedLength(source: ExplainSource): Int =
        when (source) {
            is ExplainSource.ProjectFile -> source.text?.length ?: 0
            is ExplainSource.OutsideFile -> source.text.length
            is ExplainSource.Text -> source.text.length
        }
}
