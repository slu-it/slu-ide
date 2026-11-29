package dev.sluide.jsonyaml

/** The comments and the comma between two members (or between a bracket and a member), in text order. */
internal class GapTokens {
    var size = 0
        private set
    var starts = IntArray(8)
        private set
    var ends = IntArray(8)
        private set
    var kinds = ByteArray(8)
        private set

    fun clear() {
        size = 0
    }

    fun add(
        start: Int,
        end: Int,
        kind: Byte,
    ) {
        if (size == starts.size) {
            starts = starts.copyOf(size * 2)
            ends = ends.copyOf(size * 2)
            kinds = kinds.copyOf(size * 2)
        }
        starts[size] = start
        ends[size] = end
        kinds[size] = kind
        size++
    }

    companion object {
        const val COMMA: Byte = 0
        const val LINE: Byte = 1
        const val BLOCK: Byte = 2
    }
}

/** What [SortGaps.resolve] found out about a gap. */
internal class GapResolution {
    /** The end of the previous member including its trailing comments (and a comma among them). */
    var trailingEnd = 0

    /** The start of the next member including the own-line comments directly above it. */
    var attachStart = 0

    /** Whether the last trailing token is a line comment, which runs to the end of its line. */
    var trailingLine = false

    /** The offset of the comma in the gap, or -1. */
    var commaAt = -1
}

/** Which comments of a gap go with the member before and which with the member after. */
internal object SortGaps {
    /**
     * Splits the gap `[prevEnd, nextStart)` whose [tokens] are given. With a previous member ([hasPrev]), the comments
     * that follow its value on the same line (and a comma) trail it; a block comment after the comma that has the next
     * key on its line does not. With a next member ([hasNext]), the own-line comments directly above it, with no blank
     * line between, attach to it; [afterOpen] (the end of the opening bracket, else -1) keeps a comment on the
     * bracket's line out. When the next key starts its line, an own-line comment at another column than the key never
     * leads it (it would bring its indentation into the slot of another member): one deeper than the key and directly
     * below the previous member trails that member (it ends that member's block), any other stays where it is.
     */
    fun resolve(
        text: String,
        tokens: GapTokens,
        prevEnd: Int,
        nextStart: Int,
        afterOpen: Int,
        hasPrev: Boolean,
        hasNext: Boolean,
        out: GapResolution,
    ) {
        val n = tokens.size
        out.commaAt = -1
        for (i in 0 until n) {
            if (tokens.kinds[i] == GapTokens.COMMA) {
                out.commaAt = tokens.starts[i]
                break
            }
        }
        val keyColumn = if (hasNext) ownLineColumn(text, nextStart) else -1
        var consumed = 0
        out.trailingEnd = prevEnd
        out.trailingLine = false
        if (hasPrev && (prevEnd == 0 || text[prevEnd - 1] != '\n')) {
            val sameLine = sameLineAsNext(text, tokens, nextStart, hasNext)
            var previous = prevEnd
            var commaSeen = false
            while (consumed < n) {
                val i = consumed
                if (hasLineBreak(text, previous, tokens.starts[i])) break
                when (tokens.kinds[i]) {
                    GapTokens.COMMA -> commaSeen = true
                    GapTokens.BLOCK -> if (commaSeen && sameLine[i]) break
                }
                previous = tokens.ends[i]
                consumed++
            }
            var below = if (consumed > 0) tokens.ends[consumed - 1] else prevEnd
            while (keyColumn >= 0 && consumed < n && tokens.kinds[consumed] != GapTokens.COMMA) {
                val start = tokens.starts[consumed]
                val deeper = ownLineColumn(text, start) > keyColumn
                if (!deeper || lineBreaks(text, below, start) != 1) break
                below = tokens.ends[consumed]
                consumed++
            }
            if (consumed > 0) {
                out.trailingEnd = tokens.ends[consumed - 1]
                out.trailingLine = tokens.kinds[consumed - 1] == GapTokens.LINE
            }
        }
        var attach = nextStart
        if (hasNext) {
            var i = n - 1
            while (i >= consumed) {
                if (tokens.kinds[i] == GapTokens.COMMA) break
                if (afterOpen >= 0 && i == 0 && !hasLineBreak(text, afterOpen, tokens.starts[0])) break
                if (lineBreaks(text, tokens.ends[i], attach) >= 2) break
                if (keyColumn >= 0 && ownLineColumn(text, tokens.starts[i]).let { it >= 0 && it != keyColumn }) break
                attach = tokens.starts[i]
                i--
            }
        }
        out.attachStart = attach
    }

    /** For each token: no line break lies between its end and the next member's key, and it is not the closing gap. */
    private fun sameLineAsNext(
        text: String,
        tokens: GapTokens,
        nextStart: Int,
        hasNext: Boolean,
    ): BooleanArray {
        val n = tokens.size
        val result = BooleanArray(n)
        for (i in n - 1 downTo 0) {
            result[i] =
                if (i == n - 1) {
                    hasNext && !hasLineBreak(text, tokens.ends[i], nextStart)
                } else {
                    !hasLineBreak(text, tokens.ends[i], tokens.starts[i + 1]) && result[i + 1]
                }
        }
        return result
    }

    /** The column of [pos] when only blanks stand before it on its line, else -1. */
    private fun ownLineColumn(
        text: String,
        pos: Int,
    ): Int {
        var i = pos - 1
        while (i >= 0 && (text[i] == ' ' || text[i] == '\t')) i--
        return if (i < 0 || text[i] == '\n') pos - i - 1 else -1
    }

    private fun hasLineBreak(
        text: String,
        from: Int,
        to: Int,
    ): Boolean = lineBreaks(text, from, to) > 0

    /** The number of line feeds in `text[from, to)`, counted up to 2. */
    private fun lineBreaks(
        text: String,
        from: Int,
        to: Int,
    ): Int {
        var count = 0
        var i = from
        while (i < to && count < 2) {
            if (text[i] == '\n') count++
            i++
        }
        return count
    }
}
