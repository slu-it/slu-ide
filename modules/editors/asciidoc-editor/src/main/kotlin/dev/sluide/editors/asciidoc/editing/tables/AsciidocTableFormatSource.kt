package dev.sluide.editors.asciidoc.editing.tables

import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.editors.intelligence.FormatSource
import javafx.scene.control.IndexRange
import java.nio.file.Path

/**
 * Reformat File and Reformat Selection of AsciiDoc sources (ADR 0198, 0212): writes every table of the file, or those
 * the selection touches, in the normalised form, as the Table menu's Format Table does. Tables with cell spans are left
 * as they are. Only Reformat: AsciiDoc has nothing to minify and no keys to sort.
 */
internal object AsciidocTableFormatSource : FormatSource {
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
        val tables = formattable(text, request.selection)
        val out = StringBuilder()
        var position = 0
        var caret = request.caret
        var shift = 0
        for (table in tables) {
            val rendered = table.normalised()
            out.append(text, position, table.start).append(rendered.text)
            position = table.end
            if (request.caret >= table.start && request.caret <= table.end) {
                caret = table.start + shift + caretIn(table, rendered, request.caret)
            } else if (request.caret > table.end) {
                caret = request.caret + shift + rendered.text.length - (table.end - table.start)
            }
            shift += rendered.text.length - (table.end - table.start)
        }
        out.append(text, position, text.length)
        val formatted = out.toString()
        if (formatted == text) return FormatResult.Unchanged
        return FormatResult.Changed(0, text.length, formatted, caret)
    }

    /** The tables [range] touches (all for null) that can be written again, in order. */
    private fun formattable(
        text: String,
        range: IndexRange?,
    ): List<AsciidocTable> =
        scanAsciidocTables(text).filter {
            !it.readOnly && (range == null || (it.start <= range.end && range.start <= it.end))
        }

    /**
     * Where [caret] of [table] is in [rendered], relative to the table's start: in a cell at its place in the cell's
     * text, on a fence or attribute line at its place in that line.
     */
    private fun caretIn(
        table: AsciidocTable,
        rendered: Rendered,
        caret: Int,
    ): Int {
        val cell = table.cellAt(caret)
        return when {
            cell >= 0 -> {
                rendered.cellStarts[cell / table.columns][cell % table.columns] + offsetIn(table, cell, caret)
            }

            caret >= table.closeStart -> {
                rendered.text.length - (table.end - caret)
            }

            caret >= table.fenceStart -> {
                rendered.fenceStart + (caret - table.fenceStart)
            }

            else -> {
                minOf(caret - table.start, rendered.fenceStart)
            }
        }
    }
}
