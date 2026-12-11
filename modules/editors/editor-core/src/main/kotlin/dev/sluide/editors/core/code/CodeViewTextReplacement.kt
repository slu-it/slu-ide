package dev.sluide.editors.core.code

import dev.sluide.textediting.TextReplacement

/**
 * Turns the area's text into [text] by replacing only what differs, as an undo step of its own; caret and scroll
 * position stay where possible. Returns whether the text changed.
 */
internal fun CodeView.replaceMinimally(text: String): Boolean {
    val replacement = TextReplacement.between(area.text, text)
    if (replacement.isEmpty) return false
    val caret = replacement.map(area.caretPosition)
    val scrollX = pane.estimatedScrollX
    val scrollY = pane.estimatedScrollY
    undoManager.preventMerge()
    area.replaceText(replacement.start, replacement.end, replacement.replacement)
    styles.highlight(text)
    area.moveTo(caret)
    // Moving the caret makes the area follow it during the next layout; lay out now, then scroll back.
    pane.layout()
    pane.scrollXToPixel(scrollX)
    pane.scrollYToPixel(scrollY)
    return true
}
