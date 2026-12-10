package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.lineChange
import dev.sluide.editors.markupediting.lineIndexAt
import dev.sluide.editors.markupediting.splitLines
import dev.sluide.editors.markupediting.touchedLines
import javafx.scene.control.IndexRange

private const val MAX_LEVEL = 5

/** The nesting level of a [marker]: its length for `*` and `.`, 1 for `-` and a number. */
private fun levelOf(marker: String) = if (marker[0] == '*' || marker[0] == '.') marker.length else 1

/**
 * A list item line: its [indent], [marker] (`*`..`*****`, `-`, `.`..`.....` or a number with its dot), the [gap]
 * after it, a checklist [box] (`[ ]`, `[x]`, `[*]`, only on `*` and `-` items) with the blanks behind it, and where the
 * item's text starts ([contentStart]).
 */
private class Item(
    val indent: String,
    val marker: String,
    val gap: String,
    val box: String?,
    val contentStart: Int,
) {
    val level = levelOf(marker)
}

/** The marker one level deeper: a `*` or `.` run gets one more, `-` becomes `**` and a number `..`. */
private fun deeper(marker: String): String =
    when (marker[0]) {
        '*', '.' -> marker + marker[0]
        '-' -> "**"
        else -> ".."
    }

/**
 * The marker of an item that goes one level shallower: a run of more than two loses one. At level 2 Asciidoctor nests
 * by marker, not by length, so the item takes the marker of the level-1 item above it ([levelOneAbove], a number
 * counted on), or `*` or `.` without one.
 */
private fun shallower(
    marker: String,
    levelOneAbove: String?,
): String {
    if (levelOf(marker) > 2) return marker.dropLast(1)
    if (levelOneAbove == null) return marker.take(1)
    val number = levelOneAbove.dropLast(1).toIntOrNull()
    return if (number == null) levelOneAbove else "${number + 1}."
}

private val ITEM = Regex("""^([ \t]*)(\*{1,5}|-|\.{1,5}|\d{1,9}\.)([ \t]+)""")
private val BOX = Regex("""\G(\[[ x*]])([ \t]+|$)""")

private fun parseItem(line: String): Item? {
    val match = ITEM.find(line) ?: return null
    val marker = match.groupValues[2]
    var end = match.range.last + 1
    var box: String? = null
    if (marker[0] == '*' || marker[0] == '-') {
        BOX.find(line, end)?.let {
            box = it.groupValues[1]
            end = it.range.last + 1
        }
    }
    return Item(match.groupValues[1], marker, match.groupValues[3], box, end)
}

/** Whether [line] starts a list item (a bullet, a dot, an explicit number). */
internal fun isListItemLine(line: String): Boolean = parseItem(line) != null

/**
 * Enter, Tab and Shift+Tab on the items of AsciiDoc lists (ADR 0212): `*`, `-`, `.` and explicit-number items, with
 * checklist boxes. Pure text functions; null is "not mine", so the editor's own key runs.
 */
internal object AsciidocListKeys : EditingKeysHook {
    /**
     * A new item below the caret's one with the same marker, its text starting with what follows the caret; a checklist
     * item gets an unchecked box, a number the next one (the items after it keep theirs). On an empty item (marker and
     * box only) the line is emptied instead: the list ends. Null for a selection, a caret before the item's text, a
     * line that is no item and a line inside a verbatim block.
     */
    override fun enter(
        text: String,
        selection: IndexRange,
    ): TextChange? {
        if (selection.length > 0) return null
        val lines = splitLines(text)
        val index = lineIndexAt(lines, selection.start)
        val line = lines[index]
        val content = line.of(text)
        val item = parseItem(content) ?: return null
        if (index in blockLineIndexes(text)) return null
        val column = selection.start - line.start
        if (content.substring(item.contentStart).isBlank()) {
            if (column < item.contentStart) return null
            return TextChange(listOf(OffsetEdit(line.start, line.end, "")), IndexRange(line.start, line.start))
        }
        if (column <= item.contentStart) return null
        val number = item.marker.dropLast(1).toIntOrNull()
        val marker = if (number == null) item.marker else "${number + 1}."
        val prefix = item.indent + marker + item.gap + (if (item.box == null) "" else "[ ] ")
        val caret = selection.start + 1 + prefix.length
        return TextChange(listOf(OffsetEdit(selection.start, selection.start, "\n$prefix")), IndexRange(caret, caret))
    }

    /**
     * The items the selection touches, each with the items below it that are deeper, one level deeper (Tab) or
     * shallower ([outdent]). An item goes at most one level deeper than the item above it and to level 5 at most, and
     * never out of level 1; such an item stays (a change without edits when none moves). Null when no touched line is an
     * item.
     */
    override fun tab(
        text: String,
        selection: IndexRange,
        outdent: Boolean,
    ): TextChange? {
        val lines = splitLines(text)
        val strs = lines.map { it.of(text) }
        val blocks = blockLineIndexes(text)
        val pairs = DelimiterPairs(strs)
        val items = strs.mapIndexed { i, s -> if (i in blocks) null else parseItem(s) }
        val levels = items.map { it?.level ?: 0 }
        val roots = touchedLines(lines, selection).filter { levels[it] > 0 }
        if (roots.isEmpty()) return null
        val moved = sortedSetOf<Int>()
        for (root in roots) {
            val subtree = listOf(root) + deeperItems(strs, levels, pairs, root)
            val allowed =
                if (outdent) {
                    levels[root] > 1
                } else {
                    val above = itemAbove(strs, levels, pairs, root) { true }
                    above != null && levels[root] <= levels[above] && subtree.all { levels[it] < MAX_LEVEL }
                }
            if (allowed) moved.addAll(subtree)
        }
        val current = items.map { it?.marker }.toMutableList()
        val now = levels.toMutableList()
        val edits = ArrayList<OffsetEdit>()
        for (i in moved) {
            val item = items[i] ?: continue
            val new =
                if (!outdent) {
                    deeper(item.marker)
                } else {
                    val above =
                        itemAbove(strs, levels, pairs, i) { k -> now[k] == 1 }?.let { current[it] }
                    shallower(item.marker, above)
                }
            current[i] = new
            now[i] = levelOf(new)
            val at = lines[i].start + item.indent.length
            edits += OffsetEdit(at, at + item.marker.length, new)
        }
        return lineChange(selection, edits)
    }
}

/**
 * The pairs of delimiter lines of [strs] (`----`, `--`, `====`, ...): a delimiter line closes the open block with the
 * same delimiter if there is one, else it opens a block; a verbatim block (`----`, `....`, `++++`, `////`) takes every
 * line up to its closer. [closerOf] maps an opening line to its closing one ([strs] size when the block is not closed),
 * [openerOf] a closing line to its opening one.
 */
private class DelimiterPairs(
    strs: List<String>,
) {
    val closerOf = HashMap<Int, Int>()
    val openerOf = HashMap<Int, Int>()

    init {
        val open = ArrayList<Pair<String, Int>>()
        var i = 0
        while (i < strs.size) {
            val content = strs[i].trimEnd()
            if (DELIMITER_LINE.matches(content)) {
                val verbatim = content[0] in "-.+/" && content.length >= 4
                val at = open.indexOfLast { it.first == content }
                if (verbatim) {
                    val closer = (i + 1 until strs.size).firstOrNull { strs[it].trimEnd() == content } ?: strs.size
                    pair(i, closer)
                    i = closer
                } else if (at >= 0) {
                    pair(open[at].second, i)
                    while (open.size > at) open.removeAt(open.lastIndex)
                } else {
                    open.add(content to i)
                }
            }
            i++
        }
        open.forEach { closerOf[it.second] = strs.size }
    }

    private fun pair(
        opener: Int,
        closer: Int,
    ) {
        closerOf[opener] = closer
        openerOf[closer] = opener
    }
}

/**
 * The item lines below [root] that belong to its subtree: the items deeper than it ([levels], 0 for no item), up to the
 * next item that is not. Text lines straight behind an item line and indented lines after a blank (a literal
 * paragraph) belong to the item; a text line after a blank ends the list, and so does a delimited block unless the line
 * above its opening delimiter is `+`, which attaches it (its lines are skipped: a list inside is its own list). The
 * closing delimiter of a block that [root] is in ends the list.
 */
private fun deeperItems(
    strs: List<String>,
    levels: List<Int>,
    pairs: DelimiterPairs,
    root: Int,
): List<Int> {
    val result = ArrayList<Int>()
    var afterBlank = false
    var k = root + 1
    while (k < strs.size) {
        val line = strs[k]
        val closer = pairs.closerOf[k]
        when {
            k in pairs.openerOf -> break
            closer != null -> if (isAttached(strs, k)) k = closer else break
            line.isBlank() -> Unit
            levels[k] > 0 -> if (levels[k] > levels[root]) result.add(k) else break
            afterBlank && !line[0].isWhitespace() -> break
        }
        afterBlank = line.isBlank()
        k++
    }
    return result
}

/** Whether the block opening at line [k] is attached to the item above by a `+` line. */
private fun isAttached(
    strs: List<String>,
    k: Int,
) = strs.getOrNull(k - 1)?.trim() == "+"

/**
 * The nearest item above [index] that [accept]s, in the same list: null at a text that starts a paragraph (not an
 * indented one, which is a literal paragraph of the item above), at a delimited block that no `+` attaches (a block
 * that is attached is skipped), at the opening delimiter of a block that [index] is in, or at the start.
 */
private fun itemAbove(
    strs: List<String>,
    levels: List<Int>,
    pairs: DelimiterPairs,
    index: Int,
    accept: (Int) -> Boolean,
): Int? {
    var k = index - 1
    while (k >= 0) {
        val line = strs[k]
        val opener = pairs.openerOf[k]
        when {
            opener != null -> if (isAttached(strs, opener)) k = opener else return null
            k in pairs.closerOf -> return null
            line.isBlank() -> Unit
            levels[k] > 0 -> if (accept(k)) return k
            !line[0].isWhitespace() && strs.getOrNull(k - 1).isNullOrBlank() -> return null
        }
        k--
    }
    return null
}
