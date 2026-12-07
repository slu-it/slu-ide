package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange

private val FENCE = Regex("^(`{3,}|~{3,})(.*)$")

/** The tab width of the line analysis in [continueList], which gets no [IndentStyle]. */
private const val TAB_WIDTH = 4

/**
 * The lines of fenced code blocks: [inside] are the lines after an opening fence up to and including the closing one,
 * [opener] the opening fence lines. Inside lines are no structure (their text is code); an opening fence is a line of
 * text at its own width, which cannot be a lazy continuation.
 */
private class Fences(
    val inside: BooleanArray,
    val opener: BooleanArray,
) {
    fun contains(index: Int): Boolean = inside[index] || opener[index]
}

/**
 * A simple scan by line from the document start: a line that is, behind its indent, quote and list markers, only a run
 * of at least three backticks or tildes opens a fence (a backtick fence's info string has no backtick); a run of the
 * same character at least as long and nothing else closes it.
 */
private fun fencedLines(strs: List<String>): Fences {
    val inside = BooleanArray(strs.size)
    val opener = BooleanArray(strs.size)
    var open: String? = null
    for ((i, line) in strs.withIndex()) {
        val current = open
        if (current != null) inside[i] = true
        val match = FENCE.matchEntire(line.substring(parseLine(line).contentStart)) ?: continue
        val run = match.groupValues[1]
        val info = match.groupValues[2]
        if (current == null) {
            if (run[0] == '~' || '`' !in info) {
                open = run
                opener[i] = true
            }
        } else if (run[0] == current[0] && run.length >= current.length && info.isBlank()) {
            open = null
        }
    }
    return Fences(inside, opener)
}

/**
 * Enter in a list item or quote line (ADR 0206); null when the editor's own Enter should run: the line is no list
 * item (`-`, `*`, `+`, `1.`, `1)`, optionally a `[ ]` task, optionally behind `>` quote markers) or quote line, the
 * caret is before or inside the marker (up to where the text starts), or the line lies in a fenced code block (also
 * one opened behind a quote or list marker).
 *
 * Otherwise the text behind the caret moves to a new line that starts like this one: same indent and quote, a bullet
 * with the same character and gap, a number one higher with the same delimiter and gap (the following items of that
 * list at that level are renumbered; the scan stops at an item or text with less or equal indent that is not of the
 * list, and at another quote depth), a task always unchecked. On an item whose text is empty, with the caret at its
 * end, the line is cut back instead, without a new line: a list item behind quote markers keeps them (`> - ` becomes
 * `> `), every other line is emptied (a quote line ends the quote, a list item loses its indent too).
 */
internal fun continueList(
    text: String,
    caret: Int,
): TextChange? {
    val lineStart = text.lastIndexOf('\n', caret - 1) + 1
    val lineEnd = text.indexOf('\n', caret).let { if (it < 0) text.length else it }
    val p = parseLine(text.substring(lineStart, lineEnd))
    if (!p.isItem && p.quote.isEmpty()) return null
    val lines = splitLines(text)
    val strs = lines.map { it.of(text) }
    val index = lineIndexAt(lines, caret)
    val fences = fencedLines(strs)
    if (fences.contains(index)) return null
    val column = caret - lineStart
    if (column <= p.contentStart) {
        if (column != lineEnd - lineStart) return null
        val kept = if (p.isItem && p.quote.isNotEmpty()) p.indent + p.quote else ""
        return TextChange(
            listOf(OffsetEdit(lineStart, lineEnd, kept)),
            IndexRange(
                lineStart + kept.length,
                lineStart + kept.length,
            ),
        )
    }
    val number = p.number
    val marker =
        when {
            number != null -> "${number + 1}${p.delimiter}"
            else -> p.listMarker.orEmpty()
        }
    val prefix = p.indent + p.quote + p.inner + marker + p.gap + (if (p.task != null) "[ ] " else "")
    val edits = mutableListOf(OffsetEdit(caret, caret, "\n$prefix"))
    if (number != null) edits.addAll(renumberFollowing(strs, lines, fences, index, p, number + 2))
    val moved = caret + 1 + prefix.length
    return TextChange(edits, IndexRange(moved, moved))
}

private fun renumberFollowing(
    strs: List<String>,
    lines: List<DocLine>,
    fences: Fences,
    index: Int,
    p: ParsedLine,
    first: Int,
): List<OffsetEdit> {
    val base = columns(p.levelWhitespace, TAB_WIDTH)
    val depth = p.quote.count { it == '>' }
    val edits = mutableListOf<OffsetEdit>()
    var expected = first
    for (j in index + 1 until strs.size) {
        if (strs[j].isBlank() || fences.inside[j]) continue
        val q = parseLine(strs[j])
        if (q.quote.count { it == '>' } != depth) break
        val width = columns(q.levelWhitespace, TAB_WIDTH)
        if (q.number != null && width == base && q.delimiter == p.delimiter) {
            val digits = lines[j].start + q.markerStart
            if (q.number != expected) edits.add(OffsetEdit(digits, digits + q.digits, "$expected"))
            expected++
        } else if (width <= base) {
            break
        }
    }
    return edits
}

/**
 * Tab and Shift+Tab on list items (ADR 0206): every list item the [selection] touches moves one level together with
 * its subtree, the lines up to the next line that is an item or text indented no deeper than the item (a text line
 * right behind a line of the item, a lazy continuation, belongs to it). Null when no touched line is an item.
 *
 * The step comes from the first touched item and is the same for all of them. Indenting nests the item under the
 * nearest item above at its own level, so the step is that parent's marker width with its gap (2 for `- `, 3 for
 * `1. `, 4 for `10. `) in spaces; an item without such a previous sibling (the first of its list or sublist)
 * cannot be nested, and Tab gives a change without edits (an indent would make it a code block). Outdenting moves the
 * item to the level of the nearest item above with less indent; without one, by [indent]'s width, never below 0 (an
 * item at column 0 gives a change without edits). Behind a quote the indent is the whitespace after the quote
 * markers. Blank lines are left alone. Null too when the first touched line lies in a fenced code block; items in
 * a fence are no items, and numbers in a fence are never rewritten. An opening fence at the width of the list or
 * less ends it, like any text after a blank line, and cannot be a lazy continuation.
 *
 * Numbered items that moved, and the later items at the levels involved up to the end of the list, are renumbered
 * from the item above at their level; the first item of a sublevel under another item is 1.
 */
internal fun indentListItems(
    text: String,
    selection: IndexRange,
    outdent: Boolean,
    indent: IndentStyle,
): TextChange? {
    val from = text.lastIndexOf('\n', selection.start - 1) + 1
    val last =
        if (selection.end > selection.start &&
            text[selection.end - 1] == '\n'
        ) {
            selection.end - 1
        } else {
            selection.end
        }
    val to = text.indexOf('\n', last).let { if (it < 0) text.length else it }
    if (text.substring(from, to).lineSequence().none { parseLine(it).isItem }) return null
    val lines = splitLines(text)
    val strs = lines.map { it.of(text) }
    val parsed = strs.map(::parseLine)
    val tab = indent.tabWidth

    fun width(p: ParsedLine) = columns(p.levelWhitespace, tab)
    val fences = fencedLines(strs)
    val touched = touchedLines(lines, selection)
    if (fences.inside[touched.first]) return null
    val items = touched.filter { parsed[it].isItem && !fences.inside[it] }
    if (items.isEmpty()) return null

    val itemWidth = width(parsed[items.first()])
    val parent = parentOf(strs, parsed, fences, items.first(), itemWidth, outdent, ::width)?.let { parsed[it] }
    if (parent == null && !outdent) return TextChange(emptyList(), selection)
    val step =
        when {
            parent == null -> minOf(itemWidth, if (indent.useTabs) tab else indent.size)
            outdent -> itemWidth - width(parent)
            else -> parent.markerWidth + maxOf(1, parent.gap.length)
        }
    val pad = " ".repeat(step)

    val affected = subtreeLines(strs, parsed, fences, items, ::width)
    val newStrs = strs.toMutableList()
    for (j in affected) {
        if (strs[j].isBlank()) continue
        val q = parsed[j]
        newStrs[j] =
            if (outdent) {
                var removed = 0
                var count = 0
                val whitespace = q.levelWhitespace
                while (count < whitespace.length && removed < step) {
                    removed += columns(whitespace[count].toString(), tab)
                    count++
                }
                strs[j].removeRange(q.levelStart, q.levelStart + count)
            } else {
                strs[j].substring(0, q.levelStart) + pad + strs[j].substring(q.levelStart)
            }
    }
    renumber(newStrs, fences, items, itemWidth, affected.last(), tab)
    val changed = strs.indices.associateWith { newStrs[it] }
    return lineChange(selection, lineEdits(text, lines, changed))
}

/** The nearest item above [first] to nest under (indent) or to move out to (outdent), null when there is none. */
private fun parentOf(
    strs: List<String>,
    parsed: List<ParsedLine>,
    fences: Fences,
    first: Int,
    itemWidth: Int,
    outdent: Boolean,
    width: (ParsedLine) -> Int,
): Int? {
    for (k in first - 1 downTo 0) {
        if (strs[k].isBlank() || fences.inside[k]) continue
        val w = width(parsed[k])
        if (parsed[k].isItem) {
            if (w < itemWidth) return if (outdent) k else null
            if (w == itemWidth && !outdent) return k
        } else if (w <= itemWidth && (fences.opener[k] || (k > 0 && strs[k - 1].isBlank()))) {
            return null
        }
    }
    return null
}

/** The indices of the [items] and of the lines of their subtrees, ascending. */
private fun subtreeLines(
    strs: List<String>,
    parsed: List<ParsedLine>,
    fences: Fences,
    items: List<Int>,
    width: (ParsedLine) -> Int,
): List<Int> {
    val affected = sortedSetOf<Int>()
    for (item in items) {
        val itemWidth = width(parsed[item])
        affected.add(item)
        var included = item
        for (k in item + 1 until strs.size) {
            if (strs[k].isBlank()) continue
            val w = width(parsed[k])
            val inside =
                fences.inside[k] || w > itemWidth ||
                    (!parsed[k].isItem && !strs[k - 1].isBlank() && !fences.opener[k])
            if (!inside) break
            affected.addAll(included + 1..k)
            included = k
        }
    }
    return affected.toList()
}

/**
 * Renumbers the numbered items from the first of [items] to the end of the list in [strs] that sit at the levels the
 * [items] had or now have ([itemWidth] is the first one's old level).
 */
private fun renumber(
    strs: MutableList<String>,
    fences: Fences,
    items: List<Int>,
    itemWidth: Int,
    lastAffected: Int,
    tab: Int,
) {
    val parsed = strs.map(::parseLine).toMutableList()

    fun width(p: ParsedLine) = columns(p.levelWhitespace, tab)
    val levels = items.map { width(parsed[it]) }.toSet() + itemWidth
    val bound = levels.min()
    var end = lastAffected
    for (j in lastAffected + 1 until strs.size) {
        if (strs[j].isBlank() || fences.inside[j]) continue
        val w = width(parsed[j])
        if (parsed[j].isItem) {
            if (w < bound) break
        } else if (w <= bound && (fences.opener[j] || strs[j - 1].isBlank())) {
            break
        }
        end = j
    }
    for (j in items.first()..end) {
        val q = parsed[j]
        if (q.number == null || fences.inside[j] || width(q) !in levels) continue
        val expected = expectedNumber(strs, parsed, fences, j, ::width) ?: continue
        val digits = q.markerStart
        strs[j] = strs[j].replaceRange(digits, digits + q.digits, "$expected")
        parsed[j] = parseLine(strs[j])
    }
}

/** The number item [j] should have from the item above at its level; null to keep it. */
private fun expectedNumber(
    strs: List<String>,
    parsed: List<ParsedLine>,
    fences: Fences,
    j: Int,
    width: (ParsedLine) -> Int,
): Int? {
    val own = width(parsed[j])
    for (k in j - 1 downTo 0) {
        if (strs[k].isBlank() || fences.inside[k]) continue
        val w = width(parsed[k])
        if (parsed[k].isItem) {
            if (w > own) continue
            if (w < own) return 1
            val above = parsed[k]
            val aboveNumber = above.number
            return if (aboveNumber != null && above.delimiter == parsed[j].delimiter) aboveNumber + 1 else null
        } else if (w <= own && (fences.opener[k] || (k > 0 && strs[k - 1].isBlank()))) {
            return null
        }
    }
    return null
}
