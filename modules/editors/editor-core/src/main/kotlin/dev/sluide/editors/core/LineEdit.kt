package dev.sluide.editors.core

import dev.sluide.textediting.TextReplacement

/**
 * An edit of a text in whole lines: lines `[line, line + removedLines)` were replaced by [insertedLines] lines. Lines
 * are the text's paragraphs, separated by `\n`. [between] tells how the lines of a saved text moved in the edited one,
 * e.g. to move marks of the saved text's lines along.
 */
data class LineEdit(
    val line: Int,
    val removedLines: Int,
    val insertedLines: Int,
) {
    companion object {
        /**
         * The lines that replacing [removed] by [inserted] edits, at a position in [line] that [startsLine] (is at the
         * start of the line) and before text that [endsLine] (starts with a line break, or is the end). Inserting or
         * removing whole lines leaves the lines around them alone: typing Enter at the end of a line adds a line below
         * it without modifying it.
         */
        internal fun of(
            line: Int,
            startsLine: Boolean,
            endsLine: Boolean,
            removed: String,
            inserted: String,
        ): LineEdit {
            val removedBreaks = removed.count { it == '\n' }
            val insertedBreaks = inserted.count { it == '\n' }
            return when {
                // Whole lines before the line the position is in, which stays as it was.
                startsLine && removed.isEmptyOr { it.endsWith('\n') } && inserted.isEmptyOr { it.endsWith('\n') } -> {
                    LineEdit(line, removedBreaks, insertedBreaks)
                }

                // Whole lines after the line the position is at the end of.
                endsLine && removed.isEmptyOr { it.startsWith('\n') } && inserted.isEmptyOr { it.startsWith('\n') } -> {
                    LineEdit(line + 1, removedBreaks, insertedBreaks)
                }

                else -> {
                    LineEdit(line, removedBreaks + 1, insertedBreaks + 1)
                }
            }
        }

        /** The lines that replacing [removed] at [position] of [text], the text before the change, by [inserted] edits. */
        internal fun at(
            text: String,
            position: Int,
            removed: String,
            inserted: String,
        ): LineEdit {
            var line = 0
            for (i in 0 until position) if (text[i] == '\n') line++
            val end = position + removed.length
            return of(
                line = line,
                startsLine = position == 0 || text[position - 1] == '\n',
                endsLine = end == text.length || text[end] == '\n',
                removed = removed,
                inserted = inserted,
            )
        }

        /** The lines that turning [old] into [new] edits, seen as one replacement; `null` if they are equal. */
        fun between(
            old: String,
            new: String,
        ): LineEdit? {
            val replacement = TextReplacement.between(old, new)
            if (replacement.isEmpty) return null
            return at(
                old,
                replacement.start,
                old.substring(replacement.start, replacement.end),
                replacement.replacement,
            )
        }

        private fun String.isEmptyOr(predicate: (String) -> Boolean) = isEmpty() || predicate(this)
    }
}
