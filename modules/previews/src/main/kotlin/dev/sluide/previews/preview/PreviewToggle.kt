package dev.sluide.previews.preview

import javafx.beans.property.BooleanProperty

/**
 * A toggle button a [Preview] adds to its view's toolbar ([Preview.toggles]), after the fold and Copy Formatted buttons and
 * only while the preview shows: [label] on it, [tooltip] on hover, pressed while [selected] is true; a click flips
 * [selected], and so does the preview. It does not take the focus. The preview keeps [selected] for the life of its
 * view. Everything on the FX thread.
 */
internal class PreviewToggle(
    val label: String,
    val tooltip: String,
    val selected: BooleanProperty,
)
