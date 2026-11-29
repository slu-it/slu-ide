package dev.sluide.jsonyaml

/** The data of a JSON text for the Sort Keys re-check. */
internal object JsonSortCanonical {
    /** The fingerprint of a text ([hash] null when it is not valid JSON), or [stopped] at a cancel. */
    class Result(
        val hash: Long?,
        val stopped: Boolean,
    )

    private class Handler(
        private val text: String,
        private val hash: CanonicalHash,
    ) : JsonHandler {
        override fun beginObject(start: Int) {
            hash.open(true, "{")
        }

        override fun endObject(end: Int) {
            hash.close()
        }

        override fun beginArray(start: Int) {
            hash.open(false, "[")
        }

        override fun endArray(end: Int) {
            hash.close()
        }

        override fun key(
            start: Int,
            end: Int,
        ) {
            hash.leaf("k", text, start, end)
        }

        override fun value(
            start: Int,
            end: Int,
        ) {
            hash.leaf("v", text, start, end)
        }
    }

    /**
     * The fingerprint of [text] (one value, or one per non-blank line in JSON Lines); [cancelled] is asked by the
     * parser every 1024 tokens.
     */
    fun of(
        text: String,
        dialect: JsonDialect,
        cancelled: () -> Boolean = { false },
    ): Result {
        val hash = CanonicalHash()
        val parser = JsonParser(text, Handler(text, hash), cancelled)
        var valid = true
        if (dialect != JsonDialect.LINES) {
            valid = parser.parse(JsonLines.bomLength(text), text.length) == null
        } else {
            JsonLines.forEach(text) { from, to, _ ->
                valid = parser.parse(from, to) == null
                valid && !parser.stopped
            }
        }
        return Result(if (valid && !parser.stopped) hash.result() else null, parser.stopped)
    }
}
