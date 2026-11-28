package dev.sluide.jsonyaml

/** Sort Keys for JSON, JSONC, JSON Lines and YAML: the members of every object or mapping in the scope, in [KeyOrder]. */
object SortKeys {
    fun json(
        text: String,
        dialect: JsonDialect,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean = { false },
    ): FormatOutcome? = JsonSortKeys().sort(text, dialect, scope, caret, cancelled)

    fun yaml(
        text: String,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean = { false },
    ): FormatOutcome? = YamlSortKeys().sort(text, scope, caret, cancelled)
}
