package dev.sluide.jsonschema.walk

import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/** Values written into a JSON or YAML text. */
internal object Literals {
    private val mapper = JsonMapper()
    private val indicators = "[]{},&*!|>'\"%@`#"
    private val numberLike =
        Regex("[-+]?(\\.\\d+|\\d[\\d_.,:]*)([eE][-+]?\\d+)?|0[xo][0-9a-fA-F_]+|[-+]?\\.(inf|Inf|INF)|\\.(nan|NaN|NAN)")
    private val words = setOf("true", "false", "yes", "no", "on", "off", "y", "n", "null", "~")
    private val dateLike = Regex("\\d{4}-\\d{2}-\\d{2}.*")

    /** Compact JSON of [node]. */
    fun json(node: JsonNode): String = mapper.writeValueAsString(node)

    fun jsonString(text: String): String = mapper.writeValueAsString(text)

    /** [text] as a plain YAML scalar when that reads back as the same string, else double-quoted. */
    fun yamlString(text: String): String = if (plainSafe(text) && !changesType(text)) text else quoted(text)

    /** A YAML key: quoted only when plain would not parse as that key. */
    fun yamlKey(text: String): String = if (plainSafe(text)) text else quoted(text)

    /** A scalar [node] as the text of a JSON or YAML document; containers as compact JSON (valid YAML flow). */
    fun render(
        node: JsonNode,
        yaml: Boolean,
    ): String = if (yaml && node.isString) yamlString(node.stringValue()) else json(node)

    private fun changesType(text: String) =
        text.lowercase() in words || numberLike.matches(text) || dateLike.matches(text)

    private fun plainSafe(text: String): Boolean {
        if (text.isEmpty() || text != text.trim() || text.any { it.code < 0x20 || it.code == 0x7f }) return false
        val first = text[0]
        if (first in indicators) return false
        if ((first == '-' || first == '?' || first == ':') && (text.length == 1 || text[1] == ' ')) return false
        return !text.contains(": ") && !text.contains(" #") && !text.endsWith(":")
    }

    private fun quoted(text: String): String = jsonString(text)
}
