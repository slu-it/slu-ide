package dev.sluide.editors.markdown.editing

import dev.sluide.editors.markupediting.readSmallText
import java.nio.file.Path

/** Longest Markdown file whose headings are read for `other.md#` completion and the anchor check: 1 MiB. */
internal const val MAX_ANCHOR_FILE_BYTES = 1024 * 1024

/** The text of another Markdown file whose headings are wanted, as [readSmallText] reads it up to [MAX_ANCHOR_FILE_BYTES]. */
internal fun readMarkdownText(path: Path): String? = readSmallText(path, MAX_ANCHOR_FILE_BYTES)
