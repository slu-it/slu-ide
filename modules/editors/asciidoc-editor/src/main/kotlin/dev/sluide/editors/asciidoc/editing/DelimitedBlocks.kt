package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.DocLine
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.lineChange
import dev.sluide.editors.markupediting.lineIndexAt
import dev.sluide.editors.markupediting.splitLines
import dev.sluide.editors.markupediting.touchedLines
import javafx.scene.control.IndexRange

internal enum class Admonition(
    val label: String,
) {
    NOTE("Note"),
    TIP("Tip"),
    IMPORTANT("Important"),
    WARNING("Warning"),
    CAUTION("Caution"),
}

private const val QUOTE = "____"
private const val LISTING = "----"
private const val SIDEBAR = "****"
private const val EXAMPLE = "===="
private const val RULE = "'''"

/**
 * Where an inserted block goes: it replaces `[from, to)` (the selected lines, or the caret's line when it is blank, or
 * nothing at the end of the caret's line), keeps [content] inside, and [before] and [after] are the line breaks that
 * make the blank lines around it (the document's start and end count as blank).
 */
private class Slot(
    val from: Int,
    val to: Int,
    val content: String,
    val before: String,
    val after: String,
)

private fun DocLine.isBlank(text: String) = of(text).isBlank()

private fun blankBefore(
    text: String,
    lines: List<DocLine>,
    index: Int,
) = if (index == 0 || lines[index - 1].isBlank(text)) "" else "\n"

private fun blankAfter(
    text: String,
    lines: List<DocLine>,
    index: Int,
) = if (index == lines.lastIndex || lines[index + 1].isBlank(text)) "" else "\n"

/**
 * The slot of a block around the [selection]: the selected lines go inside it; with no selection the block is empty,
 * on the caret's line when that is blank, else behind it.
 */
private fun slotFor(
    text: String,
    lines: List<DocLine>,
    selection: IndexRange,
): Slot {
    if (selection.length > 0) {
        val touched = touchedLines(lines, selection)
        val from = lines[touched.first].start
        val to = lines[touched.last].end
        return Slot(
            from,
            to,
            text.substring(from, to),
            blankBefore(text, lines, touched.first),
            blankAfter(text, lines, touched.last),
        )
    }
    val index = lineIndexAt(lines, selection.start)
    val line = lines[index]
    if (line.isBlank(text)) {
        return Slot(line.start, line.end, "", blankBefore(text, lines, index), blankAfter(text, lines, index))
    }
    return Slot(line.end, line.end, "", "\n\n", blankAfter(text, lines, index))
}

/** The length of the run of [char] that [line] is by itself (at least 4, as Asciidoctor wants for a delimiter), else 0. */
private fun runLength(
    line: String,
    char: Char,
): Int {
    val trimmed = line.trim()
    return if (trimmed.length >= MIN_DELIMITER && trimmed.all { it == char }) trimmed.length else 0
}

private const val MIN_DELIMITER = 4

/**
 * The lengths of the delimiters of the blocks of [char] still open after [lines], outermost first: a run closes the
 * innermost block when it is as long as that block's delimiter, else it opens a nested one.
 */
private fun openDelimiters(
    lines: List<String>,
    char: Char,
): List<Int> {
    val open = ArrayList<Int>()
    for (line in lines) {
        val length = runLength(line, char)
        if (length == 0) continue
        val innermost = open.lastOrNull()
        if (innermost != null && innermost == length) open.removeAt(open.lastIndex) else open.add(length)
    }
    return open
}

/**
 * The delimiter line for a block of [base]'s kind around [slot]: Asciidoctor closes a block at the first line equal to
 * its delimiter, so it must differ from every such line inside the block and from the delimiters of the blocks still
 * open at the slot. When one of them is as long as [base], the delimiter is one longer than the longest.
 */
private fun delimiterFor(
    text: String,
    slot: Slot,
    base: String,
): String {
    val char = base[0]
    val open = openDelimiters(text.substring(0, slot.from).lines(), char)
    val longest = (open + slot.content.lines().map { runLength(it, char) }).max()
    return if (longest >= base.length) char.toString().repeat(longest + 1) else base
}

/**
 * A block of [base] delimiter lines, with a [header] line above when given, around the selected lines; the delimiter is
 * longer where the content or an enclosing block has one like it ([delimiterFor]).
 */
private fun delimited(
    text: String,
    selection: IndexRange,
    base: String,
    header: String? = null,
): TextChange {
    val slot = slotFor(text, splitLines(text), selection)
    val delimiter = delimiterFor(text, slot, base)
    val top = if (header == null) "" else header + "\n"
    val block = top + delimiter + "\n" + slot.content + "\n" + delimiter
    val contentStart = slot.from + slot.before.length + top.length + delimiter.length + 1
    return TextChange(
        listOf(OffsetEdit(slot.from, slot.to, slot.before + block + slot.after)),
        IndexRange(contentStart, contentStart + slot.content.length),
    )
}

/** Whether the `_` run on line [index] opens a block (rather than closing the one it follows). */
private fun opensBlock(
    text: String,
    lines: List<DocLine>,
    index: Int,
): Boolean {
    val before = openDelimiters(lines.subList(0, index).map { it.of(text) }, '_')
    val upTo = openDelimiters(lines.subList(0, index + 1).map { it.of(text) }, '_')
    return upTo.size > before.size
}

/**
 * A quote block (ADR 0212): `____` lines around the selected lines, a longer run when they hold such a line. When the
 * touched lines are enclosed exactly by two equal lines of `_` (4 or more; the caret inside counts) and the upper one
 * opens a block (it is no closing line of the block above), these two lines go instead.
 */
internal fun toggleQuote(
    text: String,
    selection: IndexRange,
): TextChange {
    val lines = splitLines(text)
    val touched = touchedLines(lines, selection)
    val enclosed =
        touched.first > 0 && touched.last < lines.lastIndex &&
            lines[touched.first - 1].of(text).trim() == lines[touched.last + 1].of(text).trim() &&
            opensBlock(text, lines, touched.first - 1)
    if (!enclosed) return delimited(text, selection, QUOTE)
    val edits =
        listOf(
            OffsetEdit(lines[touched.first - 1].start, lines[touched.first].start, ""),
            OffsetEdit(lines[touched.last].end, lines[touched.last + 1].end, ""),
        )
    return lineChange(selection, edits)
}

/**
 * A listing block (ADR 0212): `----` lines around the selected lines, each on its own line with a blank line before
 * and after unless one is there already; the selection ends on the content. With nothing selected the block is empty
 * with the caret on its empty line: on the caret's line when that is blank, else behind it.
 */
internal fun insertCodeBlock(
    text: String,
    selection: IndexRange,
): TextChange = delimited(text, selection, LISTING)

/**
 * A listing block as [insertCodeBlock] with a `[source,language]` line above, or `[source]` for a blank [language].
 * A `,`, `]` or line break in the language is dropped: it would end the attribute line.
 */
internal fun insertSourceBlock(
    text: String,
    selection: IndexRange,
    language: String,
): TextChange {
    val name = language.filter { it !in ",]\n\r" }.trim()
    return delimited(text, selection, LISTING, if (name.isEmpty()) "[source]" else "[source,$name]")
}

/** An admonition block: `[NOTE]` (the [kind]'s name) over `====` lines around the selected lines. */
internal fun insertAdmonition(
    text: String,
    selection: IndexRange,
    kind: Admonition,
): TextChange = delimited(text, selection, EXAMPLE, "[${kind.name}]")

/** A sidebar block: `****` lines around the selected lines. */
internal fun insertSidebar(
    text: String,
    selection: IndexRange,
): TextChange = delimited(text, selection, SIDEBAR)

/** An example block: `====` lines around the selected lines. */
internal fun insertExample(
    text: String,
    selection: IndexRange,
): TextChange = delimited(text, selection, EXAMPLE)

/**
 * A horizontal rule `'''` on its own line with blank lines around it (ADR 0212). It takes the caret's line when that is
 * blank, else it goes behind the last selected line; no text is replaced. The caret ends at the end of the rule.
 */
internal fun insertRule(
    text: String,
    selection: IndexRange,
): TextChange {
    val lines = splitLines(text)
    val slot =
        if (selection.length == 0 && lines[lineIndexAt(lines, selection.start)].isBlank(text)) {
            val index = lineIndexAt(lines, selection.start)
            Slot(
                lines[index].start,
                lines[index].end,
                "",
                blankBefore(text, lines, index),
                blankAfter(text, lines, index),
            )
        } else {
            val index = touchedLines(lines, selection).last
            Slot(lines[index].end, lines[index].end, "", "\n\n", blankAfter(text, lines, index))
        }
    val caret = slot.from + slot.before.length + RULE.length
    return TextChange(listOf(OffsetEdit(slot.from, slot.to, slot.before + RULE + slot.after)), IndexRange(caret, caret))
}
