package dev.sluide.jsonschema.walk

import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.BooleanNode

/** A value a schema allows: [node] is a scalar, [doc] the entry of `markdownEnumDescriptions`/`enumDescriptions`. */
internal class AllowedValue(
    val node: JsonNode,
    val doc: String?,
)

/** What a set of schema nodes (from [SchemaWalker]) says about the value they describe. */
internal object SchemaFacts {
    private fun structural(scopes: List<SchemaScope>) = scopes.filterNot { it.annotationOnly }.map { it.node }

    /** The declared types in order; a node without `type` that has properties or items counts as object or array. */
    fun types(scopes: List<SchemaScope>): List<String> {
        val nodes = structural(scopes)
        val declared = LinkedHashSet<String>()
        for (node in nodes) {
            val type = node.get("type") ?: continue
            if (type.isString) {
                declared += type.stringValue()
            } else {
                type.values().filter { it.isString }.forEach {
                    declared +=
                        it.stringValue()
                }
            }
        }
        if (declared.isNotEmpty()) return declared.toList()
        val inferred = LinkedHashSet<String>()
        for (node in nodes) {
            if (listOf(
                    "properties",
                    "patternProperties",
                    "additionalProperties",
                ).any { node.get(it)?.isObject == true }
            ) {
                inferred +=
                    "object"
            }
            if (listOf("items", "prefixItems").any { node.has(it) }) inferred += "array"
        }
        return inferred.toList()
    }

    /** `enum` for a value limited to listed values, else the types joined by ` | `; null when nothing is known. */
    fun detail(scopes: List<SchemaScope>): String? {
        val types = types(scopes)
        val limited = structural(scopes).any { (it.get("enum")?.size() ?: 0) > 0 || it.has("const") }
        return if (limited && types.size <= 1) "enum" else types.joinToString(" | ").ifEmpty { null }
    }

    fun title(scopes: List<SchemaScope>): String? =
        scopes.firstNotNullOfOrNull {
            it.node
                .get("title")
                ?.takeIf { t ->
                    t.isString && t.stringValue().isNotBlank()
                }?.stringValue()
        }

    /**
     * `markdownDescription`, else `description`, of the first node that has one. A `markdownDescription` is Markdown
     * as given (the viewer drops HTML itself); a `description` is plain text, so its `<` is escaped (`<job_id>` must
     * not read as a tag).
     */
    fun description(scopes: List<SchemaScope>): String? {
        for (scope in scopes) {
            for (key in listOf("markdownDescription", "description")) {
                val raw =
                    scope.node
                        .get(key)
                        ?.takeIf { it.isString }
                        ?.stringValue() ?: continue
                val text = (if (key == "description") raw.replace("<", "\\<") else raw).trim()
                if (text.isNotEmpty()) return text
            }
        }
        return null
    }

    /** The first `default` that is not null. */
    fun default(scopes: List<SchemaScope>): JsonNode? =
        scopes.firstNotNullOfOrNull { it.node.get("default")?.takeIf { d -> !d.isNull } }

    fun deprecated(scopes: List<SchemaScope>): Boolean =
        scopes.any {
            it.node.get("deprecated") == BooleanNode.TRUE || it.node.get("deprecationMessage")?.isString == true
        }

    /** The scalar values of `enum` and `const`, in schema order, without duplicates. */
    fun allowed(scopes: List<SchemaScope>): List<AllowedValue> {
        val result = ArrayList<AllowedValue>()
        for (node in structural(scopes)) {
            val docs = node.get("markdownEnumDescriptions") ?: node.get("enumDescriptions")
            node.get("enum")?.takeIf { it.isArray }?.values()?.forEachIndexed { i, value ->
                result += AllowedValue(value, docs?.get(i)?.takeIf { it.isString }?.stringValue())
            }
            node.get("const")?.let { result += AllowedValue(it, null) }
        }
        return result.filter { !it.node.isContainer }.distinctBy { it.node }
    }
}
