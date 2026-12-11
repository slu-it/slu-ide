package dev.sluide.editors.markdown

import dev.sluide.editors.preview.TaskBox
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.node.ListItem

/**
 * The box (`[ ]`, `[x]`) of the task item of [text] whose first line is [line] (0-based, a `data-line` of the preview
 * page), read from the document as the renderer parses it, `null` if no task item starts there or [line] lies outside
 * [text]: a task item is a list item that the task list extension gave a [TaskListItemMarker] before its first
 * paragraph, so `[ ]` in a paragraph, a code block or raw HTML never is one. The range is in [text], which keeps its
 * front matter.
 */
internal fun markdownTaskBox(
    text: String,
    line: Int,
): TaskBox? {
    var found: TaskBox? = null
    MarkdownRenderer.parse(text, frontMatter = true).walk { node ->
        val box = if (node is ListItem && node.sourceSpans.first().lineIndex == line) boxOf(node, text) else null
        if (box == null) {
            Step.INTO
        } else {
            found = box
            Step.STOP
        }
    }
    return found
}

/** The box of the list [item] if it is a task item, with the range of its brackets in [text]. */
private fun boxOf(
    item: ListItem,
    text: String,
): TaskBox? {
    val marker = item.firstChild as? TaskListItemMarker ?: return null
    // The marker is always followed by the paragraph it was cut from. CommonMark matches the box after unescaping, so
    // its source may spell the box otherwise (`\[ ]`, `&#91; ]`, `[&#32;]`): a box has its `]` two chars after the
    // paragraph's start only when written as one, since no other spelling of `[` or a space is that short.
    val start =
        marker.next.sourceSpans
            .first()
            .inputIndex
    if (text.getOrNull(start + 2) != ']') return null
    return TaskBox(start, start + 3, marker.isChecked)
}
