package dev.sluide.editors.markdown.editing.links

/**
 * Where the caret is inside a link destination: [path] is the typed destination up to `#` (without a leading `<`),
 * [fragment] the text after `#` or null, [bracketed] whether it starts with `<`, and [anchor] the offset of the part
 * being completed (behind the last `/` of the path, or behind the `#`).
 */
internal class LinkContext(
    val path: String,
    val fragment: String?,
    val bracketed: Boolean,
    val anchor: Int,
)

private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")
private val FENCE_OPEN = Regex("^ {0,3}(`{3,}|~{3,})(.*)$")

/**
 * The link destination the caret is in, by this rule over the text (`\n` line breaks):
 * - on the caret's line, the last `](` before the caret opens the destination; what follows up to the caret is the
 *   typed destination;
 * - it must not be closed yet: a plain destination has no whitespace, `)` or `<`, one starting with `<` has no `>`;
 *   neither has a backslash, and a plain one with a scheme (`http:`, `mailto:`) is no path;
 * - the `](` must not lie inside an inline code span of the line (a backtick run closed by a run of the same length;
 *   an unmatched run is plain text) nor inside fenced code (a line of three or more backticks or tildes after at most
 *   three spaces, up to a line of the same character, at least as long, and nothing else; a backtick fence's opening
 *   line has no backtick behind its marker).
 * Reference definitions (`[x]: dest`) and destinations across lines are not completed.
 */
internal fun linkContext(
    text: String,
    caret: Int,
): LinkContext? {
    val lineStart = text.lastIndexOf('\n', caret - 1) + 1
    val lineEnd = text.indexOf('\n', caret).let { if (it < 0) text.length else it }
    val line = text.substring(lineStart, lineEnd)
    val inLine = caret - lineStart
    val open = line.lastIndexOf("](", inLine - 2)
    if (open < 0) return null
    val destination = line.substring(open + 2, inLine)
    val bracketed = destination.startsWith('<')
    val body = if (bracketed) destination.substring(1) else destination
    val closed =
        if (bracketed) {
            '>' in body
        } else {
            body.any { it.isWhitespace() || it == ')' || it == '<' }
        }
    if (closed || '\\' in body || (!bracketed && SCHEME.containsMatchIn(body))) return null
    if (codeSpans(line).any { open in it } || inFencedCode(text.substring(0, lineStart))) return null
    val bodyStart = lineStart + open + 2 + (if (bracketed) 1 else 0)
    val hash = body.indexOf('#')
    return if (hash >= 0) {
        LinkContext(body.substring(0, hash), body.substring(hash + 1), bracketed, bodyStart + hash + 1)
    } else {
        LinkContext(body, null, bracketed, bodyStart + body.lastIndexOf('/') + 1)
    }
}

/** The ranges of the inline code spans of [line]: a backtick run up to the next run of the same length. */
private fun codeSpans(line: String): List<IntRange> {
    val spans = mutableListOf<IntRange>()
    var i = 0
    while (i < line.length) {
        if (line[i] != '`') {
            i++
            continue
        }
        val length = runLength(line, i)
        var j = i + length
        var close = -1
        while (j < line.length) {
            if (line[j] != '`') {
                j++
                continue
            }
            val other = runLength(line, j)
            if (other == length) {
                close = j
                break
            }
            j += other
        }
        if (close < 0) {
            i += length
        } else {
            spans += i until close + length
            i = close + length
        }
    }
    return spans
}

private fun runLength(
    line: String,
    start: Int,
): Int {
    var end = start
    while (end < line.length && line[end] == line[start]) end++
    return end - start
}

/** Whether the end of [before] (the lines above the caret's line, with their trailing line break) is inside a fence. */
private fun inFencedCode(before: String): Boolean {
    var fence: String? = null
    for (line in before.split('\n')) {
        val open = fence
        if (open == null) {
            val match = FENCE_OPEN.matchEntire(line) ?: continue
            val marker = match.groupValues[1]
            if (marker[0] == '`' && '`' in match.groupValues[2]) continue
            fence = marker
        } else if (closesFence(line, open)) {
            fence = null
        }
    }
    return fence != null
}

private fun closesFence(
    line: String,
    open: String,
): Boolean {
    val trimmed = line.trimStart(' ')
    if (line.length - trimmed.length > 3) return false
    val run = trimmed.takeWhile { it == open[0] }
    return run.length >= open.length && trimmed.substring(run.length).isBlank()
}
