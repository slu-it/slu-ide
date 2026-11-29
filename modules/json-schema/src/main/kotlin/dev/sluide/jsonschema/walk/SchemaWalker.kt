package dev.sluide.jsonschema.walk

import dev.sluide.jsonyaml.JsonArray
import dev.sluide.jsonyaml.JsonObject
import dev.sluide.jsonyaml.JsonScalar
import dev.sluide.jsonyaml.JsonValue
import dev.sluide.jsonyaml.PathSegment
import dev.sluide.jsonyaml.ScalarKind
import tools.jackson.databind.JsonNode
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds the schema nodes that apply at an instance path of a document: descends through `properties`,
 * `patternProperties`, `additionalProperties`, `items`, `prefixItems` and `additionalItems`, and expands every node
 * through `$ref`, `allOf`, `anyOf`/`oneOf` (union), `if`/`then`/`else` (all of them) and `dependentSchemas`/`dependencies`.
 * A visited set of (node, base) and a depth cap keep a schema that refers to itself from looping.
 */
internal class SchemaWalker(
    private val index: SchemaIndex,
) {
    private class Visit(
        val node: JsonNode,
        val base: String,
    ) {
        override fun equals(other: Any?) = other is Visit && other.node === node && other.base == base

        override fun hashCode() = System.identityHashCode(node) * 31 + base.hashCode()
    }

    private val patterns = ConcurrentHashMap<String, Regex>()

    /**
     * The nodes that apply at [path] (empty when none does). With an [instance] (the document's root value), a
     * `oneOf`/`anyOf` branch whose string `const`/`enum` discriminator differs from the instance's member is left out.
     */
    fun schemasAt(
        path: List<PathSegment>,
        instance: JsonValue? = null,
    ): List<SchemaScope> {
        var value = instance
        var current = expand(index.rootScope, value)
        for (segment in path) {
            value = childInstance(value, segment)
            val next = ArrayList<SchemaScope>()
            for (leaf in current) {
                if (leaf.annotationOnly) continue
                for (child in children(leaf, segment)) {
                    for (expanded in expand(child, value)) if (next.none { it.node === expanded.node }) next += expanded
                }
            }
            if (next.isEmpty()) return emptyList()
            current = next.take(MAX_LEAVES)
        }
        return current
    }

    /** [scope] and everything it applies through references and combinators. */
    fun expand(
        scope: SchemaScope,
        instance: JsonValue? = null,
    ): List<SchemaScope> = ArrayList<SchemaScope>().also { expand(scope, instance, it, HashSet(), 0) }

    private fun expand(
        scope: SchemaScope,
        instance: JsonValue?,
        out: MutableList<SchemaScope>,
        seen: MutableSet<Visit>,
        depth: Int,
    ) {
        val node = scope.node
        if (!node.isObject || depth > MAX_DEPTH || out.size >= MAX_LEAVES) return
        val base = index.effectiveBase(scope.base, node)
        if (!seen.add(Visit(node, base))) return
        val resource = scope.resource
        val ref = node.get("\$ref")?.takeIf { it.isString }?.stringValue()
        val ignoresSiblings = ref != null && resource.legacy
        out += SchemaScope(node, base, resource, annotationOnly = ignoresSiblings)
        if (ref != null) index.resolveRef(base, ref, resource)?.let { expand(it, instance, out, seen, depth + 1) }
        if (ignoresSiblings) return

        fun all(key: String) =
            node
                .get(key)
                ?.takeIf { it.isArray }
                ?.values()
                .orEmpty()
                .map { SchemaScope(it, base, resource) }
        all("allOf").forEach { expand(it, instance, out, seen, depth + 1) }
        for (key in listOf("anyOf", "oneOf")) {
            val branches = all(key)
            val kept =
                if (instance is JsonObject) {
                    branches
                        .filterNot {
                            mismatch(
                                it,
                                instance,
                                depth,
                            )
                        }.ifEmpty { branches }
                } else {
                    branches
                }
            kept.forEach { expand(it, instance, out, seen, depth + 1) }
        }
        for (key in listOf("if", "then", "else")) {
            node.get(key)?.let { expand(SchemaScope(it, base, resource), instance, out, seen, depth + 1) }
        }
        for (key in listOf("dependentSchemas", "dependencies")) {
            node.get(key)?.takeIf { it.isObject }?.values()?.forEach {
                expand(SchemaScope(it, base, resource), instance, out, seen, depth + 1)
            }
        }
    }

    private fun mismatch(
        branch: SchemaScope,
        instance: JsonObject,
        depth: Int,
    ): Boolean {
        val leaves = ArrayList<SchemaScope>()
        expand(branch, null, leaves, HashSet(), depth + 1)
        return leaves.any { leaf ->
            !leaf.annotationOnly &&
                leaf.node.get("properties")?.properties().orEmpty().any { (name, schema) ->
                    val allowed = discriminator(schema) ?: return@any false
                    val member = instance.members.lastOrNull { it.key == name }?.value as? JsonScalar
                    member != null && member.kind == ScalarKind.STRING && member.text !in allowed
                }
        }
    }

    private fun discriminator(schema: JsonNode): Set<String>? {
        schema.get("const")?.takeIf { it.isString }?.let { return setOf(it.stringValue()) }
        val values = schema.get("enum")?.takeIf { it.isArray && it.size() > 0 }?.values() ?: return null
        if (values.any { !it.isString }) return null
        return values.map { it.stringValue() }.toSet()
    }

    private fun childInstance(
        instance: JsonValue?,
        segment: PathSegment,
    ): JsonValue? =
        when {
            segment is PathSegment.Key && instance is JsonObject -> {
                instance.members
                    .lastOrNull { it.key == segment.name }
                    ?.value
            }

            segment is PathSegment.Index && instance is JsonArray -> {
                instance.items.getOrNull(segment.index)
            }

            else -> {
                null
            }
        }

    private fun children(
        leaf: SchemaScope,
        segment: PathSegment,
    ): List<SchemaScope> {
        val node = leaf.node

        fun scope(child: JsonNode) = SchemaScope(child, leaf.base, leaf.resource)
        return when (segment) {
            is PathSegment.Key -> {
                val found = ArrayList<SchemaScope>()
                node.get("properties")?.get(segment.name)?.let { found += scope(it) }
                node.get("patternProperties")?.properties().orEmpty().forEach { (pattern, schema) ->
                    if (matches(pattern, segment.name)) found += scope(schema)
                }
                if (found.isEmpty()) {
                    val extra =
                        node.get("additionalProperties")?.takeIf { it.isObject } ?: node.get("unevaluatedProperties")
                    extra?.takeIf { it.isObject }?.let { found += scope(it) }
                }
                found
            }

            is PathSegment.Index -> {
                val prefix = node.get("prefixItems")?.takeIf { it.isArray }
                val items = node.get("items")
                val additional = node.get("additionalItems")
                when {
                    prefix != null && segment.index < prefix.size() -> {
                        listOf(scope(prefix.get(segment.index)))
                    }

                    items != null && items.isArray -> {
                        listOfNotNull(
                            (items.get(segment.index) ?: additional)?.takeIf {
                                it.isObject
                            },
                        ).map(::scope)
                    }

                    items != null && items.isObject -> {
                        listOf(scope(items))
                    }

                    else -> {
                        listOfNotNull(additional?.takeIf { it.isObject }).map(::scope)
                    }
                }
            }
        }
    }

    private fun matches(
        pattern: String,
        name: String,
    ): Boolean {
        val regex =
            patterns.getOrPut(pattern) {
                try {
                    Regex(pattern)
                } catch (_: IllegalArgumentException) {
                    NEVER
                }
            }
        return regex !== NEVER && regex.containsMatchIn(name)
    }

    private companion object {
        const val MAX_DEPTH = 64
        const val MAX_LEAVES = 2000
        val NEVER = Regex("(?!)")
    }
}
