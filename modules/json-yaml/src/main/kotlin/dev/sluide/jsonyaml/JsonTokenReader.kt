package dev.sluide.jsonyaml

/**
 * Reads a filtered view of the tokens of `text[from, to)`, see [Mode]. An error token is returned as such. Behind the
 * safety re-check of the JSON transforms and their caret anchor.
 */
internal class JsonTokenReader(
    private val text: String,
    from: Int,
    to: Int,
    private val mode: Mode,
) {
    enum class Mode {
        /** Everything but the comments. */
        SIGNIFICANT,

        /** What Minify keeps: no comments, no trailing commas. */
        MINIFIED,

        /** Tokens and comments, in text order. */
        ALL,

        /** Tokens and comments without the commas: a comma may move across a comment, nothing else may. */
        ALL_WITHOUT_COMMAS,
    }

    var kind = JsonTokenKind.END
        private set
    var start = from
        private set
    var end = from
        private set

    private val scanner = JsonScanner(text, to, from)
    private var heldKind: JsonTokenKind? = null
    private var heldStart = 0
    private var heldEnd = 0

    /** Moves to the next token; false at the end of the range. */
    fun next(): Boolean {
        heldKind?.let {
            take(it, heldStart, heldEnd)
            heldKind = null
            return it != JsonTokenKind.END
        }
        while (true) {
            scanner.next()
            val k = scanner.kind
            val comment = k == JsonTokenKind.LINE_COMMENT || k == JsonTokenKind.BLOCK_COMMENT
            when {
                k == JsonTokenKind.END -> {
                    take(k, scanner.start, scanner.end)
                    return false
                }

                skips(k, comment) -> {
                    continue
                }

                k == JsonTokenKind.COMMA && mode == Mode.MINIFIED -> {
                    return commaOrNothing()
                }

                else -> {
                    take(k, scanner.start, scanner.end)
                    return true
                }
            }
        }
    }

    private fun skips(
        kind: JsonTokenKind,
        comment: Boolean,
    ) = when (mode) {
        Mode.ALL -> false
        Mode.ALL_WITHOUT_COMMAS -> kind == JsonTokenKind.COMMA
        Mode.SIGNIFICANT, Mode.MINIFIED -> comment
    }

    /** At a comma: the comma, unless a closing bracket follows (then that bracket, the comma is a trailing one). */
    private fun commaOrNothing(): Boolean {
        val commaStart = scanner.start
        val commaEnd = scanner.end
        do {
            scanner.next()
        } while (scanner.kind == JsonTokenKind.LINE_COMMENT || scanner.kind == JsonTokenKind.BLOCK_COMMENT)
        val k = scanner.kind
        if (k == JsonTokenKind.END_OBJECT || k == JsonTokenKind.END_ARRAY) {
            take(k, scanner.start, scanner.end)
        } else {
            heldKind = k
            heldStart = scanner.start
            heldEnd = scanner.end
            take(JsonTokenKind.COMMA, commaStart, commaEnd)
        }
        return true
    }

    private fun take(
        kind: JsonTokenKind,
        start: Int,
        end: Int,
    ) {
        this.kind = kind
        this.start = start
        this.end = end
    }

    /** Whether the tokens [this] reads equal those [other] reads, by kind and by text. */
    fun sameAs(other: JsonTokenReader): Boolean {
        while (true) {
            val more = next()
            if (more != other.next()) return false
            if (!more) return true
            if (kind != other.kind || kind == JsonTokenKind.ERROR) return false
            if (end - start != other.end - other.start) return false
            if (!text.regionMatches(start, other.text, other.start, end - start)) return false
        }
    }

    companion object {
        /**
         * The [CaretAnchor] of [caret] among the tokens [mode] reads from [from]: the non-whitespace characters of the
         * tokens before it. A caret inside a token is anchored at that token's start and its offset in it (a string or a
         * comment holds whitespace that must not be counted; any other token holds none, so it is the same either
         * way); a caret inside a comment [mode] drops counts what precedes the comment.
         */
        fun anchorOf(
            text: String,
            from: Int,
            caret: Int,
            mode: Mode,
        ): CaretAnchor {
            val reader = JsonTokenReader(text, from, text.length, mode)
            var count = 0
            while (reader.next() && reader.start < caret) {
                if (caret < reader.end) return CaretAnchor(count, caret - reader.start)
                count += FormatCaret.nonWhitespace(text, reader.start, minOf(reader.end, caret))
            }
            return CaretAnchor(count)
        }
    }
}
