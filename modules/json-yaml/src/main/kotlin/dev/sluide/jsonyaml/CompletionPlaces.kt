package dev.sluide.jsonyaml

/**
 * Where completion happens in a JSON or YAML text: the [document] (a YAML `---` document, 0 for JSON), the [path] of
 * the object whose key is typed ([Role.KEY]) or of the value being typed ([Role.VALUE]), and the token being typed:
 * `[replaceStart, replaceEnd)` includes its quotes (and the closing quote that an editor added after the caret).
 *
 * [presentKeys] are the string keys of the object (KEY only; empty for VALUE), without the key being typed. [quoted]
 * is true when the token was started with a quote. [indent]: in YAML the member indentation of the object (KEY) or
 * of the entry that holds the value (VALUE: the column of its key, or of its `-`); in JSON the indentation of the
 * caret's line.
 *
 * A KEY place whose last [path] segment is an [PathSegment.Index], with empty [presentKeys] and no `key:` typed on
 * that item yet (`- na‸`, `[na‸`, `on: [pu‸`), is also the scalar item itself: the word being typed may be an item
 * value, so a consumer offers the item schema's enum, const and boolean values there as well as its keys.
 *
 * [flow] is true for a YAML place inside a flow collection (`{...}` or `[...]`): there a key cannot start a block
 * line, and `,`, `[`, `]`, `{` and `}` end a plain scalar. Always false for JSON.
 *
 * Known limit (JSON): a new key after the last member, before the comma is typed (`{"a": 1 "‸`), gives no place.
 */
data class CompletionPlace(
    val document: Int,
    val path: List<PathSegment>,
    val role: Role,
    val replaceStart: Int,
    val replaceEnd: Int,
    val presentKeys: Set<String>,
    val quoted: Boolean,
    val indent: String,
    val flow: Boolean = false,
) {
    enum class Role { KEY, VALUE }
}

/** Finds the [CompletionPlace] at a caret in partly typed, usually invalid text. */
object CompletionPlaces {
    /**
     * The place at [caret] in [text], or null where completion makes no sense: in a comment, in a string that is
     * neither a key nor a value, after a finished value, in JSON Lines ([dialect] is [JsonDialect.LINES]) and outside
     * the text. [dialect] is ignored for YAML.
     */
    fun at(
        text: String,
        caret: Int,
        yaml: Boolean,
        dialect: JsonDialect?,
    ): CompletionPlace? =
        if (yaml) YamlCompletionPlaces.at(text, caret) else JsonCompletionPlaces.at(text, caret, dialect)
}
