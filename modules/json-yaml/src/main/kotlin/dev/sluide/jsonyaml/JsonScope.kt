package dev.sluide.jsonyaml

/**
 * Checks a JSON text and finds the smallest value covering a selection, in one parse (iterative, like the checks).
 * Behind JSON Reformat and Minify; Sort Keys reuses it.
 */
internal object JsonScope {
    sealed interface Result {
        /** The smallest value covering the selection: `[start, end)`. */
        data class Span(
            val start: Int,
            val end: Int,
        ) : Result

        /** The text is valid and nothing narrower than the whole document covers the selection (or none was given). */
        data object Whole : Result

        /** The first syntax error (in a [strict] parse also the first comment or trailing comma), at [offset]. */
        data class SyntaxError(
            val offset: Int,
        ) : Result

        data object Cancelled : Result
    }

    /**
     * Parses `text[from, to)`. [selection] (non-empty, inside the text) is widened to the smallest value that covers
     * it: a member's value or an element; a selection that touches a key, spans several items or leaves the root value
     * gets its container, or [Result.Whole]. A [strict] parse refuses comments and trailing commas like errors.
     */
    fun analyze(
        text: String,
        strict: Boolean,
        from: Int,
        to: Int,
        selection: FormatScope?,
        cancelled: () -> Boolean,
    ): Result {
        val finder = Finder(strict, selection)
        val parser = JsonParser(text, finder, cancelled)
        val error = parser.parse(from, to)
        if (parser.stopped) return Result.Cancelled
        val offset = listOfNotNull(finder.violation.takeIf { it >= 0 }, error?.start).minOrNull()
        return when {
            offset != null -> Result.SyntaxError(offset)
            finder.bestStart >= 0 -> Result.Span(finder.bestStart, finder.bestEnd)
            else -> Result.Whole
        }
    }

    private class Finder(
        private val strict: Boolean,
        selection: FormatScope?,
    ) : JsonHandler {
        private val selStart = selection?.start ?: -1
        private val selEnd = selection?.end ?: -1
        var violation = -1
        var bestStart = -1
        var bestEnd = -1
        private var starts = IntArray(16)
        private var depth = 0

        private fun violate(at: Int) {
            if (strict && (violation < 0 || at < violation)) violation = at
        }

        override fun comment(
            start: Int,
            end: Int,
        ) = violate(start)

        override fun trailingComma(
            start: Int,
            end: Int,
        ) = violate(start)

        override fun beginObject(start: Int) = push(start)

        override fun beginArray(start: Int) = push(start)

        override fun endObject(end: Int) = consider(starts[--depth], end)

        override fun endArray(end: Int) = consider(starts[--depth], end)

        override fun value(
            start: Int,
            end: Int,
        ) = consider(start, end)

        private fun push(start: Int) {
            if (depth == starts.size) starts = starts.copyOf(depth * 2)
            starts[depth++] = start
        }

        /** Values nest, so among those covering the selection the one starting last is the smallest. */
        private fun consider(
            start: Int,
            end: Int,
        ) {
            if (selStart >= 0 && start <= selStart && selEnd <= end && start > bestStart) {
                bestStart = start
                bestEnd = end
            }
        }
    }
}
