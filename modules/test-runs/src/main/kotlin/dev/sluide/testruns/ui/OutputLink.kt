package dev.sluide.testruns.ui

/**
 * A `path:line` or `path:line:column` in a line of output: its characters [start] until [end], its [path] and 1-based
 * [line].
 */
internal data class OutputLink(
    val start: Int,
    val end: Int,
    val path: String,
    val line: Int,
)

/** The `path:line[:column]` places in [line]. */
internal fun outputLinks(line: String): List<OutputLink> =
    PLACE
        .findAll(line)
        .mapNotNull { match ->
            match.groupValues[2].toIntOrNull()?.let { number ->
                OutputLink(match.range.first, match.range.last + 1, match.groupValues[1], number)
            }
        }.toList()

/**
 * The links of [lines] joined with line breaks, as ranges of that text (start inclusive, end exclusive): the places
 * whose path [isLink] accepts.
 */
internal fun linkSpans(
    lines: List<String>,
    isLink: (String) -> Boolean,
): List<Pair<Int, Int>> {
    val spans = mutableListOf<Pair<Int, Int>>()
    var offset = 0
    for (line in lines) {
        for (link in outputLinks(line)) if (isLink(link.path)) spans += offset + link.start to offset + link.end
        offset += line.length + 1
    }
    return spans
}

/**
 * A path (no Windows paths) whose file name has an extension that starts with a letter (`12:30` is a time), not
 * inside a longer path or after a colon (`https://host.rs:80`), then `:line` and maybe `:column`, not followed by a
 * word character or a slash.
 */
private val PLACE = Regex("""(?<![\w.\-/:])([\w.\-/]*\.[A-Za-z]\w*):(\d+)(?::\d+)?(?![\w/])""")
