package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.intelligence.KeyPathPlace

/** One item of the copy menu as data: its [label] and the [text] a click copies, `null` for an item that is disabled. */
internal data class CopyChoice(
    val label: String,
    val text: String?,
)

/** What the key that copies in the default notation does. */
internal sealed interface DefaultCopy {
    /** Copy [text]. */
    data class Text(
        val text: String,
    ) : DefaultCopy

    /** Copy nothing; tell [message]. */
    data class Refused(
        val message: String,
    ) : DefaultCopy
}

/**
 * The items of the copy menu for [place] (the place at the caret): one per notation, or one disabled item saying why
 * there are none ([fresh]: the index fits the text).
 */
internal fun copyChoices(
    place: KeyPathPlace?,
    fresh: Boolean,
): List<CopyChoice> {
    if (!fresh) return listOf(CopyChoice("(checking…)", null))
    val copies = place?.copies
    if (copies.isNullOrEmpty()) return listOf(CopyChoice("(no value at the caret)", null))
    return copies.map { copy ->
        val shown = if (copy.text == null) copy.label else "${copy.label}   ${copy.text}"
        val reason = copy.disabledReason
        if (reason == null) CopyChoice(shown, copy.text) else CopyChoice("$shown ($reason)", null)
    }
}

/** What the copy key does with [place], the place at the caret of a fresh index. */
internal fun defaultCopy(place: KeyPathPlace?): DefaultCopy {
    val copies = place?.copies
    if (copies.isNullOrEmpty()) return DefaultCopy.Refused("No value at the caret")
    val first = copies.first()
    val text = first.text
    if (first.disabledReason == null && text != null) return DefaultCopy.Text(text)
    return DefaultCopy.Refused((first.disabledReason ?: "No path to copy").replaceFirstChar { it.uppercaseChar() })
}
