package dev.sluide.editors.preview

/** A task item's box in the source: [start] is the `[`, [end] after the `]`, [checked] its state. */
data class TaskBox(
    val start: Int,
    val end: Int,
    val checked: Boolean,
)
