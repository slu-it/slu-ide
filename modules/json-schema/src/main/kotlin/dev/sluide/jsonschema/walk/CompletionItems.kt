package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaItem
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.BooleanNode
import tools.jackson.databind.node.NullNode

/** The items of a completion, from the schema nodes at the place ([SchemaWalker.schemasAt]). */
internal object CompletionItems {
    private class Property(
        val label: String,
        val scopes: List<SchemaScope>,
    )

    /**
     * The properties of [scopes] without [present], in schema order, deprecated ones last. [indent] is the member
     * indentation of the object (YAML).
     *
     * Insert: JSON `"key": ` and YAML `key: `, each followed by a scalar default (JSON-encoded; in YAML plain where
     * that reads back as the same string, else double-quoted). A YAML key whose schema is only an object (or only an
     * array) and has no scalar default inserts `key:`, a line break, [indent] and two spaces (and `- ` for an array);
     * in a YAML [flow] collection it inserts `key: ` only, and a key or default with `,[]{}` is quoted.
     */
    fun keys(
        walker: SchemaWalker,
        scopes: List<SchemaScope>,
        present: Set<String>,
        indent: String,
        yaml: Boolean,
        flow: Boolean = false,
    ): List<SchemaItem> {
        val found = LinkedHashMap<String, MutableList<SchemaScope>>()
        for (leaf in scopes) {
            if (leaf.annotationOnly) continue
            val declared =
                leaf.node
                    .get("properties")
                    ?.properties()
                    .orEmpty()
            for ((key, schema) in declared) {
                if (key in present) continue
                found.getOrPut(key) { ArrayList() } += SchemaScope(schema, leaf.base, leaf.resource)
            }
        }
        val properties = found.map { (key, own) -> Property(key, own.flatMap { walker.expand(it) }) }
        return properties
            .sortedBy { SchemaFacts.deprecated(it.scopes) }
            .map {
                SchemaItem(
                    it.label,
                    keyInsert(it, indent, yaml, flow),
                    SchemaFacts.detail(it.scopes),
                    SchemaFacts.description(it.scopes),
                )
            }
    }

    private fun keyInsert(
        property: Property,
        indent: String,
        yaml: Boolean,
        flow: Boolean,
    ): String {
        val default = scalarDefault(property.scopes)
        if (!yaml) return Literals.jsonString(property.label) + ": " + default?.let(Literals::json).orEmpty()
        val head = Literals.yamlKey(property.label, flow) + ":"
        if (default != null) return head + " " + Literals.render(default, true, flow)
        if (flow) return "$head "
        return when (SchemaFacts.types(property.scopes)) {
            listOf("object") -> "$head\n$indent  "
            listOf("array") -> "$head\n$indent  - "
            else -> "$head "
        }
    }

    /** The default when it is a string that is not empty, a number or a boolean: what can be written after a key. */
    private fun scalarDefault(scopes: List<SchemaScope>): JsonNode? =
        SchemaFacts.default(scopes)?.takeIf {
            (it.isString && it.stringValue().isNotEmpty()) || it.isNumber ||
                it.isBoolean
        }

    /**
     * The `enum` and `const` values of [scopes], `true` and `false` for a boolean, `null` for a null type; a scalar
     * default (not an empty string) first; `null` only for a type that is nothing else. Strings are quoted in JSON
     * and plain in YAML unless they need quotes (in a [flow] collection also for `,[]{}`).
     */
    fun values(
        scopes: List<SchemaScope>,
        yaml: Boolean,
        flow: Boolean = false,
    ): List<SchemaItem> {
        val types = SchemaFacts.types(scopes)
        val values = SchemaFacts.allowed(scopes).toMutableList()

        fun addMissing(node: JsonNode) {
            if (values.none { it.node == node }) values += AllowedValue(node, null)
        }
        if ("boolean" in types) {
            addMissing(BooleanNode.TRUE)
            addMissing(BooleanNode.FALSE)
        }
        // `null` beside another type is the usual "not set": never worth inserting
        if (types == listOf("null")) addMissing(NullNode.instance)
        val default = scalarDefault(scopes)
        val ordered =
            if (default == null) {
                values
            } else {
                listOf(AllowedValue(default, values.firstOrNull { it.node == default }?.doc)) +
                    values.filter { it.node != default }
            }
        return ordered.map { valueItem(it, yaml, flow) }
    }

    private fun valueItem(
        value: AllowedValue,
        yaml: Boolean,
        flow: Boolean,
    ): SchemaItem {
        val node = value.node
        val label = if (node.isString) node.stringValue() else Literals.json(node)
        val detail =
            when {
                node.isString -> "string"
                node.isBoolean -> "boolean"
                node.isNull -> "null"
                node.isIntegralNumber -> "integer"
                else -> "number"
            }
        return SchemaItem(label, Literals.render(node, yaml, flow), detail, value.doc)
    }
}
