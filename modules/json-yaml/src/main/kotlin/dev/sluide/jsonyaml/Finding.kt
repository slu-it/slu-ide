package dev.sluide.jsonyaml

enum class FindingSeverity { ERROR, WARNING }

/** Replaces `[start, end)` of the analysed text with [text]; UTF-16 offsets. */
data class TextEdit(
    val start: Int,
    val end: Int,
    val text: String,
)

/** A quick fix: the [edits] all refer to the text that was analysed. */
data class FindingFix(
    val title: String,
    val edits: List<TextEdit>,
)

/** A problem at `[start, end)` (UTF-16 offsets into the analysed text; the range may be empty at the end). */
data class Finding(
    val start: Int,
    val end: Int,
    val severity: FindingSeverity,
    val message: String,
    val code: String,
    val fixes: List<FindingFix> = emptyList(),
)
