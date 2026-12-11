package dev.sluide.editors.core

import javafx.scene.control.IndexRange

/** The words of a text and of a part of it, as [WordCounter] counts them; [selected] is null without a selection. */
data class WordCountResult(
    val words: Int,
    val selected: Int?,
)

/**
 * Counts the words of [text] and, when [selection] is not empty, of the selected part, for the words item of the status
 * line ([ExtensibleCodeEditor.setWordCounter], ADR 0213); off the FX thread. [selection] is in [text]'s offsets.
 */
fun interface WordCounter {
    fun count(
        text: String,
        selection: IndexRange,
    ): WordCountResult
}
