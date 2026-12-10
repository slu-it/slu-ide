package dev.sluide.editors.asciidoc.editing.links

import dev.sluide.editors.asciidoc.editing.verbatimCloser

/**
 * Where the caret is inside the target of a link macro: the [macro] (`xref:`, `include::`, `image::`, `image:`,
 * `link:` or `<<`), the typed [path] (up to `#`, still as written, with its escapes), the [fragment] after a `#` (null
 * while there is none; for `<<` a target without `#` is a fragment of this document, its [path] empty), and the
 * [anchor] offset of the part being completed: behind the last `/` of the path, or behind the `#`.
 */
internal class AsciidocLinkContext(
    val macro: String,
    val path: String,
    val fragment: String?,
    val anchor: Int,
) {
    /** Whether the target is an image's: relative to the document's `imagesdir`. */
    val isImage: Boolean get() = macro.startsWith("image")
}

// Asciidoctor reads `xlink:` as a link and `ximage:` as an image: no word boundary before a macro. The block macros
// `include::` and `image::` start the line.
private val MACRO_TARGET = Regex("""(xref:|include::|image::|image:|link:)([^\s\[\]<>]*)$""")
private val ANGLE_TARGET = Regex("""<<([^\s,<>\[\]]*)$""")
private val BLOCK_MACROS = setOf("include::", "image::")

// Inside `pass:[...]`, or inside a constrained `+...+` (the opening plus at a word boundary, before the caret still
// unclosed): a heuristic over the typed line, which Asciidoctor's own inline parser would decide.
private val PASSTHROUGH = Regex("""pass:[a-z,]*\[[^\]]*$|(?<![\w+])\+[^+\s][^+]*$""")

/**
 * The link target the caret is in, by this rule over the text (`\n` line breaks): on the caret's line, the last
 * `xref:`, `include::`, `image::`, `image:` or `link:` before the caret (the block macros only at the line's start) or `<<`
 * opens a target that has no whitespace and no `[` up to the caret. Not on a comment line, nor inside a verbatim block
 * or an indented literal paragraph ([opaqueLines]), nor inside a passthrough (`pass:[...]`, `+...+`). Only an `xref:` or `<<` target has a fragment; a `#` in another
 * macro's target ends the completion.
 */
internal fun asciidocLinkContext(
    text: String,
    caret: Int,
): AsciidocLinkContext? {
    val lineStart = text.lastIndexOf('\n', caret - 1) + 1
    if (opaqueLines(text.substring(0, caret).split('\n')).last()) return null
    val before = text.substring(lineStart, caret)
    if (PASSTHROUGH.containsMatchIn(before)) return null
    val angle = ANGLE_TARGET.find(before)
    if (angle != null) {
        // The target runs to the caret: the pattern is anchored at the end.
        return contextOf("<<", caret - angle.groupValues[1].length, angle.groupValues[1])
    }
    val match = MACRO_TARGET.find(before) ?: return null
    val macro = match.groupValues[1]
    if (macro in BLOCK_MACROS && match.range.first != 0) return null
    return contextOf(macro, caret - match.groupValues[2].length, match.groupValues[2])
}

private fun contextOf(
    macro: String,
    start: Int,
    target: String,
): AsciidocLinkContext? {
    val hash = target.indexOf('#')
    return when {
        macro == "<<" && hash < 0 -> {
            AsciidocLinkContext(macro, "", target, start)
        }

        hash < 0 -> {
            AsciidocLinkContext(macro, target, null, start + target.lastIndexOf('/') + 1)
        }

        macro == "xref:" || macro == "<<" -> {
            AsciidocLinkContext(macro, target.substring(0, hash), target.substring(hash + 1), start + hash + 1)
        }

        else -> {
            null
        }
    }
}

/**
 * Per line of [lines] whether it is no markup text: inside a delimited listing (`----`), literal (`....`),
 * passthrough (`++++`) or comment (`////`) block or a backtick fence, one of their delimiter lines, a `//` comment line (not `///`), or a
 * line of an indented literal paragraph (a blank or tab first, after a blank line or another such line). A block ends
 * at a line equal to its opening one (as Asciidoctor requires); one never closed runs to the end.
 */
internal fun opaqueLines(lines: List<String>): BooleanArray {
    val opaque = BooleanArray(lines.size)
    var open: String? = null
    var afterBlank = true
    var literal = false
    for ((index, line) in lines.withIndex()) {
        val trimmed = line.trimEnd()
        val closer = verbatimCloser(trimmed)
        if (open != null) {
            opaque[index] = true
            if (trimmed == open) open = null
        } else if (closer != null) {
            opaque[index] = true
            open = closer
        } else {
            literal = trimmed.isNotEmpty() && line[0] in " \t" && (afterBlank || literal)
            opaque[index] = literal || (trimmed.startsWith("//") && trimmed.getOrNull(2) != '/')
        }
        afterBlank = trimmed.isEmpty()
    }
    return opaque
}
