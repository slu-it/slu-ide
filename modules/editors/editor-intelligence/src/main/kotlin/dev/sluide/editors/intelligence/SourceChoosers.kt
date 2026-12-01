package dev.sluide.editors.intelligence

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.symbols.editorAnchor
import dev.sluide.editors.intelligence.ui.PopupCell
import dev.sluide.editors.intelligence.ui.SearchPopup

/** One item of [showSourceChooser]: its [label] and the muted [detail] at the right of the row. */
data class SourceChoice(
    val label: String,
    val detail: String?,
)

/** The indexes of [choices] whose label contains [query], ignoring case, in order; all of them for a blank query. */
internal fun matchingChoices(
    choices: List<SourceChoice>,
    query: String,
): List<Int> = choices.indices.filter { query.isBlank() || choices[it].label.contains(query, ignoreCase = true) }

/**
 * FX thread. Opens the search popup at [editor] (as File Structure does), filtering [choices] by the typed text
 * (case-insensitive substring of the label), [selected] selected first; [onChoose] gets the taken one's index in
 * [choices]. [placeholder] shows while nothing matches. The popup's keys are its own (ADR 0149); it gives the focus
 * back to the editor.
 */
fun showSourceChooser(
    editor: ExtensibleCodeEditor,
    choices: List<SourceChoice>,
    selected: Int?,
    placeholder: String,
    onChoose: (Int) -> Unit,
) {
    val popup = SearchPopup<Int>({ editorAnchor(editor) }, { PopupCell(choices[it].label, choices[it].detail) })
    popup.placeholder = placeholder
    popup.onChoose = onChoose
    popup.onQuery = { query ->
        val shown = matchingChoices(choices, query)
        popup.setItems(shown, if (query.isBlank()) selected?.takeIf { it in shown } else null)
    }
    if (popup.open()) popup.onQuery("")
}
