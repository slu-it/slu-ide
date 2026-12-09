package dev.sluide.editors.markupediting.tables

import javafx.scene.input.KeyCode

/**
 * The size the Insert Table popup offers (ADR 0206): [columns] × [rows] body rows (the header row comes on top), each
 * 1 to [MAX].
 */
internal data class TableSize(
    val columns: Int,
    val rows: Int,
) {
    /** As the popup shows it: "3 × 2". */
    val label: String get() = "$columns × $rows"

    /** The size after the key [code]: Right and Left change the columns, Down and Up the rows; other keys none. */
    fun after(code: KeyCode): TableSize =
        when (code) {
            KeyCode.RIGHT -> resized(columns + 1, rows)
            KeyCode.LEFT -> resized(columns - 1, rows)
            KeyCode.DOWN -> resized(columns, rows + 1)
            KeyCode.UP -> resized(columns, rows - 1)
            else -> this
        }

    private fun resized(
        newColumns: Int,
        newRows: Int,
    ) = TableSize(newColumns.coerceIn(1, MAX), newRows.coerceIn(1, MAX))

    /** Whether the square in [column] and [row] (0-based) is part of this size. */
    fun covers(
        column: Int,
        row: Int,
    ): Boolean = column < columns && row < rows

    companion object {
        const val MAX = 10

        /** The size the popup opens with. */
        val START = TableSize(3, 2)

        /** The size up to the square in [column] and [row] (0-based), which the pointer is on. */
        fun upTo(
            column: Int,
            row: Int,
        ): TableSize = TableSize(column + 1, row + 1)
    }
}
