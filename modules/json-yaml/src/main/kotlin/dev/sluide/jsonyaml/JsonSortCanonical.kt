package dev.sluide.jsonyaml

/** The data of a JSON text for the Sort Keys re-check. */
internal object JsonSortCanonical {
    private class Handler(
        private val text: String,
        private val hash: CanonicalHash,
    ) : JsonHandler {
        override fun beginObject(start: Int) = hash.open(true, "{")

        override fun endObject(end: Int) = hash.close()

        override fun beginArray(start: Int) = hash.open(false, "[")

        override fun endArray(end: Int) = hash.close()

        override fun key(
            start: Int,
            end: Int,
        ) = hash.leaf("k", text, start, end)

        override fun value(
            start: Int,
            end: Int,
        ) = hash.leaf("v", text, start, end)
    }

    /** The fingerprint of [text] (one value, or one per non-blank line in JSON Lines), null when it is invalid. */
    fun of(
        text: String,
        dialect: JsonDialect,
    ): Long? {
        val hash = CanonicalHash()
        val parser = JsonParser(text, Handler(text, hash)) { false }
        if (dialect != JsonDialect.LINES) {
            return if (parser.parse(JsonLines.bomLength(text), text.length) == null) hash.result() else null
        }
        var valid = true
        JsonLines.forEach(text) { from, to, _ ->
            if (!(from until to).all { text[it].isWhitespace() }) valid = parser.parse(from, to) == null
            valid
        }
        return if (valid) hash.result() else null
    }
}
