package dev.sluide.jsonyaml

/** A value of a JSON or YAML document; [start] and [end] are the UTF-16 range `[start, end)` in the text. */
sealed interface JsonValue {
    val start: Int
    val end: Int
}

data class JsonObject(
    override val start: Int,
    override val end: Int,
    val members: List<JsonMember>,
) : JsonValue

/**
 * An object member: the unescaped [key] and the range of its token (with its quotes in JSON). A YAML alias key is
 * `*name`, and a key that is a collection is its source text.
 */
data class JsonMember(
    val key: String,
    val keyStart: Int,
    val keyEnd: Int,
    val value: JsonValue,
)

data class JsonArray(
    override val start: Int,
    override val end: Int,
    val items: List<JsonValue>,
) : JsonValue

/** A scalar: [text] is the unescaped string, the literal as written for numbers, or the anchor name of an ALIAS. */
data class JsonScalar(
    override val start: Int,
    override val end: Int,
    val kind: ScalarKind,
    val text: String,
) : JsonValue

/** ALIAS is a YAML alias, never expanded. */
enum class ScalarKind { STRING, INTEGER, NUMBER, BOOLEAN, NULL, ALIAS }

/** A YAML `---` document, or the whole JSON text; [root] is null when it has no value. */
data class JsonDocument(
    val root: JsonValue?,
    val start: Int,
    val end: Int,
)
