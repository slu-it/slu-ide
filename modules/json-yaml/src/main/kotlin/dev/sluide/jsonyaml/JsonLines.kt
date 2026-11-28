package dev.sluide.jsonyaml

/** The physical lines of a JSON Lines text: the one loop behind the checks and the key path index. */
internal object JsonLines {
    /** 1 when [text] starts with a byte order mark, else 0. */
    fun bomLength(text: String) = if (text.startsWith('\uFEFF')) 1 else 0

    /**
     * Calls [body] with the start, the end (a CR before the LF is outside) and the 0-based number of each line after
     * the byte order mark, blank ones included, until it returns false.
     */
    fun forEach(
        text: String,
        body: (from: Int, to: Int, line: Int) -> Boolean,
    ) {
        var from = bomLength(text)
        var line = 0
        while (from < text.length) {
            val newline = text.indexOf('\n', from).let { if (it < 0) text.length else it }
            val lineEnd = if (newline > from && text[newline - 1] == '\r') newline - 1 else newline
            if (!body(from, lineEnd, line++)) return
            from = newline + 1
        }
    }
}
