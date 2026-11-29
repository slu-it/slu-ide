package dev.sluide.jsonyaml

/** Value trees with offsets, for the schema engine. */
object JsonTrees {
    /**
     * The tree of the JSON [text]: one document covering the text, whose root is null for a blank text. Null when
     * [cancelled] says so (asked every 1024 tokens), an empty list for a syntax error (the checks report it) and for
     * [JsonDialect.LINES], which has no tree. Comments and trailing commas are accepted in every other dialect: the
     * checks flag them in STRICT, the structure is there.
     */
    fun json(
        text: String,
        dialect: JsonDialect,
        cancelled: () -> Boolean,
    ): List<JsonDocument>? {
        if (dialect == JsonDialect.LINES) return emptyList()
        val bom = JsonLines.bomLength(text)
        if (text.isBlank()) return listOf(JsonDocument(null, 0, text.length))
        val builder = JsonTreeBuilder(text)
        val parser = JsonParser(text, builder, cancelled)
        val error = parser.parse(bom, text.length)
        if (parser.stopped) return null
        if (error != null) return emptyList()
        return listOf(JsonDocument(builder.root, 0, text.length))
    }

    fun yaml(
        text: String,
        cancelled: () -> Boolean,
    ): List<JsonDocument>? = emptyList()
}
