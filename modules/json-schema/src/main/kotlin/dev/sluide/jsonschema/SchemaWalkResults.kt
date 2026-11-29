package dev.sluide.jsonschema

/** One completion: [label] is shown, [insert] replaces the token being typed, [detail] is the type, [doc] Markdown. */
data class SchemaItem(
    val label: String,
    val insert: String,
    val detail: String?,
    val doc: String?,
)

/** The Markdown of a hover. */
data class SchemaDoc(
    val markdown: String,
)

/** Replaces `[start, end)` of the text with [text]; the edits of one fix never overlap. */
data class SchemaEdit(
    val start: Int,
    val end: Int,
    val text: String,
)
