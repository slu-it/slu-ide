package dev.sluide.jsonschema.validate

import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory

/**
 * The message of an error in our words, in the style of the live checks (`docs/features/json-yaml-checks.md`): a
 * sentence with a period, keys and strings in double quotes. The library's message, capitalised and cut to 200
 * characters, stands for the keywords not listed here (and when the error lacks what the wording needs).
 */
internal object Messages {
    private const val MAX_LENGTH = 200
    private const val MAX_VALUES = 10
    private const val MAX_PATTERN = 100
    private val WITH_AN = setOf("object", "array", "integer")
    private val factory = JsonNodeFactory.instance

    // The wording of a keyword from its error and its value in the schema; null when the schema value is not usable.
    private val wordings: Map<String, (RawError, JsonNode) -> String?> =
        buildMap {
            put("type") { error, schema -> typeMessage(error, schema) }
            put("enum") { _, schema -> "Expected one of: ${values(schema)}." }
            put("const") { _, schema -> "Expected $schema." }
            put("pattern") { _, schema ->
                schema.takeIf { it.isString }?.let {
                    "Does not match the pattern ${quote(
                        cut(it.stringValue(), MAX_PATTERN),
                    )}."
                }
            }
            mapOf(
                "minimum" to "at least",
                "maximum" to "at most",
                "exclusiveMinimum" to "more than",
                "exclusiveMaximum" to "less than",
            ).forEach { (keyword, bound) -> put(keyword) { _, schema -> "Expected $bound $schema." } }
            counted("minLength", "at least", "character", "characters")
            counted("maxLength", "at most", "character", "characters")
            counted("minItems", "at least", "item", "items")
            counted("maxItems", "at most", "item", "items")
            counted("minProperties", "at least", "property", "properties")
            counted("maxProperties", "at most", "property", "properties")
        }

    private fun MutableMap<String, (RawError, JsonNode) -> String?>.counted(
        keyword: String,
        bound: String,
        singular: String,
        plural: String,
    ) {
        put(keyword) { _, schema -> "Expected $bound $schema ${if (schema.toString() == "1") singular else plural}." }
    }

    fun of(error: RawError): String {
        if (error.summary) return "Does not match any of the allowed forms."
        val schema = error.schemaNode
        val ours =
            when {
                error.keyword in RawError.UNKNOWN_KEYS -> error.property?.let { "Unknown key ${quote(it)}." }
                schema == null -> null
                else -> wordings[error.keyword]?.invoke(error, schema)
            }
        return ours ?: sentence(error.libraryMessage())
    }

    /** [text] as a JSON string, double quotes included. */
    fun quote(text: String): String = factory.stringNode(text).toString()

    // A capital, a period and at most MAX_LENGTH characters, an ellipsis where it was cut.
    private fun sentence(message: String): String {
        val cut = if (message.length < MAX_LENGTH) message else message.take(MAX_LENGTH - 2) + "…"
        val capital = cut.replaceFirstChar { it.uppercaseChar() }
        return if (capital.endsWith(".") || capital.endsWith("…")) capital else "$capital."
    }

    private fun cut(
        text: String,
        max: Int,
    ) = if (text.length <= max) text else text.take(max) + "…"

    private fun values(array: JsonNode): String {
        val shown =
            array
                .values()
                .asSequence()
                .take(MAX_VALUES)
                .joinToString(", ") { it.toString() }
        return if (array.size() > MAX_VALUES) "$shown, …" else shown
    }

    private fun typeMessage(
        error: RawError,
        expected: JsonNode,
    ): String? {
        val found = error.instanceNode ?: return null
        val names = (if (expected.isArray) expected.values().toList() else listOf(expected)).filter { it.isString }
        if (names.isEmpty()) return null
        return "Expected ${names.joinToString(" or ") { article(it.stringValue()) }}, found ${article(typeOf(found))}."
    }

    private fun typeOf(node: JsonNode) =
        when {
            node.isObject -> "object"
            node.isArray -> "array"
            node.isString -> "string"
            node.isBoolean -> "boolean"
            node.isNull -> "null"
            node.isIntegralNumber -> "integer"
            else -> "number"
        }

    private fun article(type: String) =
        when {
            type == "null" -> "null"
            type in WITH_AN -> "an $type"
            else -> "a $type"
        }
}
