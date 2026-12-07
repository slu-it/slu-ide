package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.editors.markdown.tables.formatTable
import dev.sluide.editors.markdown.tables.layoutLines
import dev.sluide.editors.markdown.tables.reformatTables
import dev.sluide.editors.markdown.tables.render
import dev.sluide.editors.markdown.tables.scanTables
import javafx.scene.control.IndexRange
import java.nio.file.Path

/**
 * Reformat File and Reformat Selection of Markdown sources (ADR 0198, ADR 0206): aligns every table of the file, or
 * those the selection touches, as the Table menu's Format Table does. Only Reformat: Markdown has nothing to minify
 * and no keys to sort.
 */
internal object MarkdownTableFormatSource : FormatSource {
    override val actions: List<FormatAction> = listOf(FormatAction.REFORMAT)

    /** The whole text as the result, which the editor shrinks to the part that differs (ADR 0198). */
    override fun format(
        file: Path,
        action: FormatAction,
        request: FormatRequest,
        cancelled: () -> Boolean,
    ): FormatResult? {
        if (cancelled()) return null
        val text = request.text
        val formatted = reformatTables(text, request.selection) ?: return FormatResult.Unchanged
        return FormatResult.Changed(0, text.length, formatted, caretAfter(text, request.selection, request.caret))
    }

    /**
     * Where [caret] goes once the tables touching [range] (all for null, as [reformatTables] picks them) are formatted:
     * in such a table at its place in its cell's text, as Format Table keeps it; elsewhere it moves with the text.
     */
    private fun caretAfter(
        text: String,
        range: IndexRange?,
        caret: Int,
    ): Int {
        var shift = 0
        for (scanned in scanTables(text)) {
            val location = scanned.location
            if (location.start > caret) break
            if (range != null && (location.start > range.end || range.start > location.end)) continue
            if (caret <= location.end) {
                return (formatTable(text, caret)?.keepingPlaceInCell(text, caret)?.selection?.start ?: caret) + shift
            }
            shift +=
                render(layoutLines(location.table), location.prefixes).text.length - (location.end - location.start)
        }
        return caret + shift
    }
}
