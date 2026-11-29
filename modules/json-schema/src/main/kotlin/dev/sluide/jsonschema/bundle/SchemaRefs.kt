package dev.sluide.jsonschema.bundle

import dev.sluide.jsonschema.match.SchemaUris
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.URISyntaxException

/**
 * The `$ref`s of a schema that leave the document. [ids] are the addresses the document answers to (normalized: its
 * base, its root `$id`/`id` and every nested `$id`), [refs] are the absolute targets of the other refs, without
 * their fragment, in document order and without repeats.
 */
internal data class RefScan(
    val ids: Set<String>,
    val refs: List<String>,
)

internal object SchemaRefs {
    // Values of these keywords are data, not schema: a `$ref` there is an example.
    private val DATA_KEYWORDS = setOf("enum", "const", "default", "examples", "example")

    // Keywords whose value maps names to schemas: a name there is a name, even one that looks like a keyword.
    private val NAME_MAPS =
        setOf("properties", "patternProperties", "definitions", "\$defs", "dependentSchemas", "dependencies")

    /** [key] is the member name, [inNameMap] says the member sits in a map of names (so [key] is no keyword). */
    private class Item(
        val key: String?,
        val value: JsonNode,
        val inNameMap: Boolean,
    )

    /**
     * Scans [root], a schema whose own address is [base], in document order. Iterative, so a deep document cannot
     * overflow the stack.
     */
    fun scan(
        root: JsonNode,
        base: String,
    ): RefScan {
        val rootId = (root.get("\$id") ?: root.get("id"))?.takeIf { it.isString }?.stringValue()
        val documentBase = rootId?.let { resolve(base, it) } ?: base
        // A root id on plain http names the document but is no place to fetch from: refs resolve against [base].
        val refBase = if (documentBase.startsWith("http:", ignoreCase = true)) base else documentBase
        val ids = linkedSetOf(normalized(base), normalized(documentBase))
        val rawRefs = mutableListOf<String>()
        val stack = ArrayDeque<Item>().apply { add(Item(null, root, false)) }
        while (stack.isNotEmpty()) {
            val item = stack.removeLast()
            val key = item.key.takeIf { !item.inNameMap }
            val value = item.value
            when {
                key in DATA_KEYWORDS -> {
                    Unit
                }

                key == "\$ref" && value.isString -> {
                    rawRefs += value.stringValue()
                }

                key == "\$id" && value.isString -> {
                    resolve(documentBase, value.stringValue())?.let {
                        ids +=
                            normalized(it)
                    }
                }

                value.isObject -> {
                    val names = key in NAME_MAPS
                    value.properties().reversed().forEach { stack.add(Item(it.key, it.value, names)) }
                }

                value.isArray -> {
                    value.values().reversed().forEach { stack.add(Item(null, it, false)) }
                }
            }
        }
        val refs = linkedSetOf<String>()
        for (ref in rawRefs) {
            if (ref.startsWith("#")) continue
            val target = (resolve(refBase, ref) ?: ref).substringBefore('#')
            if (normalized(target) !in ids) refs += target
        }
        return RefScan(ids, refs.toList())
    }

    private fun resolve(
        base: String,
        ref: String,
    ): String? =
        try {
            URI(base).resolve(ref).toString()
        } catch (_: URISyntaxException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun normalized(uri: String): String = SchemaUris.normalize(uri) ?: uri
}
