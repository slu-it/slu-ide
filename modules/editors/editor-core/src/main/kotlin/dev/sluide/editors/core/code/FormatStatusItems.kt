package dev.sluide.editors.core.code

import dev.sluide.textediting.LineEnding
import dev.sluide.textediting.TextEncoding

/** The encoding item's text: `UTF-8`, `Windows-1252`, or `Invalid UTF-8` for a file that is no encoding (`null`). */
internal fun encodingLabel(encoding: TextEncoding?): String = encoding?.label ?: "Invalid UTF-8"

/** The line endings item's text: `LF`, `CRLF` or `CR`. */
internal fun lineEndingLabel(ending: LineEnding): String = ending.name
