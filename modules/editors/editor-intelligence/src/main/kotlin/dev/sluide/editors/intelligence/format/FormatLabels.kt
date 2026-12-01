package dev.sluide.editors.intelligence.format

import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.textediting.TextReplacement

/** The label of [action] in the menus: the "File" form, or the "Selection" form [hasSelection] (ADR 0198). */
internal fun formatLabel(
    action: FormatAction,
    hasSelection: Boolean,
): String =
    when (action) {
        FormatAction.REFORMAT -> if (hasSelection) "Reformat Selection" else "Reformat File"
        FormatAction.MINIFY -> if (hasSelection) "Minify Selection" else "Minify File"
        FormatAction.SORT_KEYS -> if (hasSelection) "Sort Keys in Selection" else "Sort Keys"
    }

/**
 * The part of [changed] that differs from [snapshot], the text it was made for: one replacement at absolute offsets,
 * the caret kept; [FormatResult.Unchanged] when nothing differs.
 */
internal fun shrink(
    snapshot: String,
    changed: FormatResult.Changed,
): FormatResult {
    val replacement = TextReplacement.between(snapshot.substring(changed.start, changed.end), changed.text)
    if (replacement.isEmpty) return FormatResult.Unchanged
    return FormatResult.Changed(
        changed.start + replacement.start,
        changed.start + replacement.end,
        replacement.replacement,
        changed.caret,
    )
}
