package dev.sluide.editors.markdown.editing

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.markupediting.TextChange
import dev.sluide.editors.markupediting.lineChange
import dev.sluide.editors.markupediting.lineEdits
import dev.sluide.editors.markupediting.lineIndexAt
import dev.sluide.editors.markupediting.splitLines
import dev.sluide.editors.markupediting.targetLines
import javafx.scene.control.IndexRange

private val HEADING = Regex("^(#{1,6})(?:[ \\t]+|$)(.*)$")

/**
 * Makes every line the [selection] touches a heading of [level] (1..6), or a paragraph with level 0 (ADR 0206).
 * The marker sits behind indent, quote and list markers (`> Note` becomes `> # Note`, `- a` becomes `- # a`). An
 * existing ATX marker (`#`..`######` and its space) is replaced; a closing `#` sequence stays. When every line
 * already has exactly [level] the lines become paragraphs. Blank lines are skipped unless the selection touches
 * only one line (a caret on an empty line gets `# `). The selection stays on the same text.
 */
internal fun setHeading(
    text: String,
    selection: IndexRange,
    level: Int,
): TextChange {
    require(level in 0..6) { "Heading level out of range: $level" }
    val lines = splitLines(text)
    val targets = targetLines(text, lines, selection)
    val heads = targets.associateWith { parseLine(lines[it].of(text)).contentStart }
    val parts = targets.associateWith { HEADING.matchEntire(lines[it].of(text).substring(heads.getValue(it))) }
    val levelOf = parts.mapValues { (_, match) -> if (match == null) 0 else match.groupValues[1].length }
    val effective = if (levelOf.values.all { it == level }) 0 else level
    val marker = if (effective > 0) "#".repeat(effective) + " " else ""
    val newLines =
        parts.mapValues { (index, match) ->
            val line = lines[index].of(text)
            val head = heads.getValue(index)
            line.substring(0, head) + marker + if (match == null) line.substring(head) else match.groupValues[2]
        }
    return lineChange(selection, lineEdits(text, lines, newLines))
}

internal enum class BlockStyle { BULLET, NUMBERED, TASK, QUOTE }

private fun hasStyle(
    line: ParsedLine,
    style: BlockStyle,
): Boolean =
    when (style) {
        BlockStyle.BULLET -> line.isBullet && line.task == null
        BlockStyle.NUMBERED -> line.number != null && line.task == null
        BlockStyle.TASK -> line.task != null
        BlockStyle.QUOTE -> line.quote.isNotEmpty()
    }

/**
 * Toggles a block [style] on the non-blank lines the [selection] touches, or on the one touched line even when blank
 * (ADR 0206). When all of them have the style it is removed (a task loses its whole marker, a quote one level);
 * otherwise it is applied to the lines that lack it, replacing another list marker (bullet, numbered, task are
 * alternatives; a converted task loses its checkbox). Indentation is kept. BULLET is `- `, TASK `- [ ] `, QUOTE `> `
 * at the indent, before any quote levels; list markers go behind the quote (`> - item`), so a quote and a list
 * toggle independently. NUMBERED numbers all touched lines consecutively from 1, including those already numbered.
 * The selection stays on the same text.
 */
internal fun toggleBlock(
    text: String,
    selection: IndexRange,
    style: BlockStyle,
): TextChange {
    val lines = splitLines(text)
    val targets = targetLines(text, lines, selection)
    val parsed = targets.associateWith { parseLine(lines[it].of(text)) }
    val remove = parsed.values.all { hasStyle(it, style) }
    var number = 0
    val newLines =
        targets.associateWith { index ->
            val line = lines[index].of(text)
            val p = parsed.getValue(index)
            when {
                !remove && hasStyle(p, style) && style != BlockStyle.NUMBERED -> {
                    line
                }

                style == BlockStyle.QUOTE -> {
                    toggleQuote(line, p, remove)
                }

                else -> {
                    val marker = if (remove) "" else listMarkerFor(style, ++number)
                    line.substring(0, p.markerStart) + marker + line.substring(p.contentStart)
                }
            }
        }
    return lineChange(selection, lineEdits(text, lines, newLines))
}

private fun listMarkerFor(
    style: BlockStyle,
    number: Int,
): String =
    when (style) {
        BlockStyle.BULLET -> "- "
        BlockStyle.NUMBERED -> "$number. "
        else -> "- [ ] "
    }

private fun toggleQuote(
    line: String,
    p: ParsedLine,
    remove: Boolean,
): String {
    if (!remove) return p.indent + "> " + line.substring(p.indent.length)
    val rest = p.quote.substring(1)
    val quote = if (rest.startsWith(" ") || rest.startsWith("\t")) rest.substring(1) else rest
    return p.indent + quote + line.substring(p.indent.length + p.quote.length)
}

/**
 * Toggles task checkboxes on the lines the [selection] touches (ADR 0206; the lines as in [toggleBlock]). A line
 * with a checkbox gets it checked or unchecked, a bullet or numbered item gets a checkbox (`- [ ] `, `1. [ ] `), a
 * plain line becomes `- [ ] line`. Afterwards all lines are tasks in one state: when no line had a checkbox they are
 * unchecked; otherwise all become checked, except that they all become unchecked when every checkbox was checked
 * (GitHub-like for mixed lines). The selection stays on the same text.
 */
internal fun toggleTask(
    text: String,
    selection: IndexRange,
): TextChange {
    val lines = splitLines(text)
    val targets = targetLines(text, lines, selection)
    val parsed = targets.associateWith { parseLine(lines[it].of(text)) }
    val tasks = parsed.values.filter { it.task != null }
    val checked = !tasks.all { it.isChecked }
    val box = if (checked) "[x]" else "[ ]"
    val newLines =
        targets.associateWith { index ->
            val line = lines[index].of(text)
            val p = parsed.getValue(index)
            when {
                p.task != null -> {
                    line.substring(0, p.contentStart - p.taskGap.length - p.task.length) + box +
                        line.substring(p.contentStart - p.taskGap.length)
                }

                p.isItem -> {
                    line.substring(0, p.contentStart) + (if (p.gap.isEmpty()) " " else "") + box + " " +
                        line.substring(p.contentStart)
                }

                else -> {
                    line.substring(0, p.contentStart) + "- " + box + " " + line.substring(p.contentStart)
                }
            }
        }
    return lineChange(selection, lineEdits(text, lines, newLines))
}

/**
 * Puts the selection into a fenced code block (ADR 0206): the fence is `` ``` `` or one backtick longer than the
 * longest run inside. A selection ending in a line break does not take it into the block. The fences are on their
 * own lines: a line break comes before the opening fence when the selection starts mid-line and behind the closing
 * one when text follows on its line. The caret ends behind the opening fence, for the language; with nothing selected
 * the block is empty and the caret is on its empty line. No blank lines are added, a fence may follow a paragraph.
 */
internal fun insertCodeBlock(
    text: String,
    selection: IndexRange,
): TextChange {
    val start = selection.start
    var end = selection.end
    if (end > start && text[end - 1] == '\n') end--
    val content = text.substring(start, end)
    val fence = "`".repeat(maxOf(3, longestBacktickRun(content) + 1))
    val before = if (start == 0 || text[start - 1] == '\n') "" else "\n"
    val after = if (end == text.length || text[end] == '\n') "" else "\n"
    val block = before + fence + "\n" + content + "\n" + fence + after
    val opening = start + before.length + fence.length
    val caret = if (content.isEmpty()) opening + 1 else opening
    return TextChange(listOf(OffsetEdit(start, end, block)), IndexRange(caret, caret))
}

/**
 * Replaces the selection by a rule `---` on its own line with a blank line before it when text comes before (a
 * `---` directly under a paragraph line would make that a heading); the caret ends on the line behind the rule, which
 * needs no blank line. A selection is replaced like typed text.
 */
internal fun insertRule(
    text: String,
    selection: IndexRange,
): TextChange {
    val start = selection.start
    val lines = splitLines(text)
    val index = lineIndexAt(lines, start)
    val lead =
        when {
            start > lines[index].start -> "\n\n"
            index == 0 -> "\n"
            lines[index - 1].of(text).isBlank() -> ""
            else -> "\n"
        }
    val rule = "$lead---\n"
    val caret = start + rule.length
    return TextChange(listOf(OffsetEdit(start, selection.end, rule)), IndexRange(caret, caret))
}
