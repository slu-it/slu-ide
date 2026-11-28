package dev.sluide.jsonyaml

/** The work behind [SortKeys.json]: walk the tokens, plan the moved members, write the result. */
internal class JsonSortKeys(
    private val maxLength: Int = FormatBuilder.MAX_LENGTH,
) {
    fun sort(
        text: String,
        dialect: JsonDialect,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean,
    ): FormatOutcome? {
        val tracker = CaretTracker(caret.coerceIn(0, text.length))
        val walk = JsonSortWalk(text, tracker, cancelled)
        if (dialect == JsonDialect.LINES) {
            JsonLines.forEach(text) { from, to, _ ->
                walk.scan(from, to)
                true
            }
        } else {
            walk.scan(JsonLines.bomLength(text), text.length)
        }
        val builder = FormatBuilder(maxLength)
        SortPlan.write(SortPlan.region(0, text.length, walk.roots), text, builder, cancelled)
        val built = builder.toString()
        return FormatFinish.finish(
            "Sort Keys",
            text,
            0,
            text.length,
            built,
            caret,
            keepsData = { true },
            anchor = { CaretAnchor(0) },
        )
    }
}
