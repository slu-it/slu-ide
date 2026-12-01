package dev.sluide.converting

import dev.sluide.editors.core.SyntaxHighlighter

/** A text format of a [FormatFamily], e.g. JSON. */
interface TextFormat {
    /** Stable identifier (`json`); pinned formats and remembered targets refer to it. */
    val id: String

    /** The label in the format pickers (`JSON`). */
    val name: String

    /** The language id the format is highlighted with (`json`), looked up in the registry; `null` means plain text. */
    val language: String?

    /** File extensions without the dot; the first one is written by Save as and Convert to. */
    val extensions: List<String>

    /**
     * The format's own highlighter, for formats the registry has no language for, e.g. the HTTP client's requests;
     * `null` (the default) leaves it to [language].
     */
    val highlighter: SyntaxHighlighter? get() = null
}

/**
 * The highlighter that shows this format's text: its own [TextFormat.highlighter], else the [languages] lookup (the
 * registry) of its [TextFormat.language]; plain text (`null`) without either.
 */
internal fun TextFormat.highlighterIn(languages: (String) -> SyntaxHighlighter?): SyntaxHighlighter? =
    highlighter ?: language?.let(languages)
