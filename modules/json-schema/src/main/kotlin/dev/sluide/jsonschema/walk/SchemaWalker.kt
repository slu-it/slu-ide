package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.regex.MatchOutcome
import dev.sluide.jsonschema.regex.TimedRegex
import dev.sluide.jsonyaml.JsonArray
import dev.sluide.jsonyaml.JsonObject
import dev.sluide.jsonyaml.JsonScalar
import dev.sluide.jsonyaml.JsonValue
import dev.sluide.jsonyaml.PathSegment
import dev.sluide.jsonyaml.ScalarKind
import tools.jackson.databind.JsonNode
import java.util.IdentityHashMap
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/**
 * Finds the schema nodes that apply at an instance path of a document: descends through `properties`,
 * `patternProperties`, `additionalProperties`, `items`, `prefixItems` and `additionalItems`, and expands every node
 * through `$ref`, `allOf`, `anyOf`/`oneOf` (union), `if`/`then`/`else` (all of them) and `dependentSchemas`/`dependencies`.
 * A `patternProperties` regex gets 30 ms per key ([TimedRegex]); one that runs out matches nothing from then on (in [SchemaIndex.patterns], so for every walker of that index).
 * A visited set of (node, base) and a depth cap keep a schema that refers to itself from looping.
 */
internal class SchemaWalker(
    private val index: SchemaIndex,
) {
    /** The (node, base) pairs of one expansion that were entered; nodes count by identity. */
    private class Seen {
        private val bases = IdentityHashMap<JsonNode, MutableSet<String>>()

        fun add(
            node: JsonNode,
            base: String,
        ) = bases.getOrPut(node) { HashSet() }.add(base)
    }

    /**
     * The nodes that apply at [path] (empty when none does). With an [instance] (the document's root value), a
     * `oneOf`/`anyOf` branch whose string `const`/`enum` discriminator differs from the instance's member is left out;
     * only what the branch requires counts (reached through `$ref` and `allOf`), not its conditions or alternatives.
     * With [typing] (a value is being typed) the member named by the last key of [path] is not a discriminator: its
     * text is unfinished.
     */
    fun schemasAt(
        path: List<PathSegment>,
        instance: JsonValue? = null,
        typing: Boolean = false,
    ): List<SchemaScope> {
        val lastKey = if (typing) (path.lastOrNull() as? PathSegment.Key)?.name else null

        // The key that is not a discriminator in the object `depth` segments down the path.
        fun skipAt(depth: Int) = if (depth == path.size - 1) lastKey else null
        var value = instance
        var current = expand(index.rootScope, value, skipAt(0))
        for ((depth, segment) in path.withIndex()) {
            value = childInstance(value, segment)
            val next = ArrayList<SchemaScope>()
            for (leaf in current) {
                if (leaf.annotationOnly) continue
                for (child in children(leaf, segment)) {
                    for (expanded in expand(child, value, skipAt(depth + 1))) {
                        if (next.none { it.node === expanded.node }) {
                            next +=
                                expanded
                        }
                    }
                }
            }
            current = next.take(MAX_LEAVES)
        }
        return current
    }

    /** [scope] and everything it applies through references and combinators. */
    fun expand(
        scope: SchemaScope,
        instance: JsonValue? = null,
        skip: String? = null,
    ): List<SchemaScope> = ArrayList<SchemaScope>().also { expand(scope, instance, skip, it, Seen(), 0, false) }

    private fun expand(
        scope: SchemaScope,
        instance: JsonValue?,
        skip: String?,
        out: MutableList<SchemaScope>,
        seen: Seen,
        depth: Int,
        requirementsOnly: Boolean,
    ) {
        val node = scope.node
        if (!node.isObject || depth > MAX_DEPTH || out.size >= MAX_LEAVES) return
        val base = index.effectiveBase(scope.base, node)
        if (!seen.add(node, base)) return
        val resource = scope.resource
        val ref = node.get("\$ref")?.takeIf { it.isString }?.stringValue()
        val ignoresSiblings = ref != null && resource.legacy
        out += SchemaScope(node, base, resource, annotationOnly = ignoresSiblings)
        if (ref !=
            null
        ) {
            index
                .resolveRef(
                    base,
                    ref,
                    resource,
                )?.let { expand(it, instance, skip, out, seen, depth + 1, requirementsOnly) }
        }
        if (ignoresSiblings) return

        fun all(key: String) =
            node
                .get(key)
                ?.takeIf { it.isArray }
                ?.values()
                .orEmpty()
                .map { SchemaScope(it, base, resource) }
        all("allOf").forEach { expand(it, instance, skip, out, seen, depth + 1, requirementsOnly) }
        if (requirementsOnly) return
        for (key in listOf("anyOf", "oneOf")) {
            val branches = all(key)
            val kept =
                if (instance is JsonObject) {
                    branches
                        .filterNot {
                            mismatch(it, instance, skip)
                        }.ifEmpty { branches }
                } else {
                    branches
                }
            kept.forEach { expand(it, instance, skip, out, seen, depth + 1, false) }
        }
        for (key in listOf("if", "then", "else")) {
            node.get(key)?.let { expand(SchemaScope(it, base, resource), instance, skip, out, seen, depth + 1, false) }
        }
        for (key in listOf("dependentSchemas", "dependencies")) {
            node.get(key)?.takeIf { it.isObject }?.values()?.forEach {
                expand(SchemaScope(it, base, resource), instance, skip, out, seen, depth + 1, false)
            }
        }
    }

    private fun mismatch(
        branch: SchemaScope,
        instance: JsonObject,
        skip: String?,
    ): Boolean {
        val leaves = ArrayList<SchemaScope>()
        expand(branch, null, null, leaves, Seen(), 0, true)
        return leaves.any { leaf ->
            !leaf.annotationOnly &&
                leaf.node.get("properties")?.properties().orEmpty().any { (name, schema) ->
                    if (name == skip) return@any false
                    val allowed = discriminator(schema) ?: return@any false
                    val member = instance.members.lastOrNull { it.key == name }?.value as? JsonScalar
                    member != null && member.kind == ScalarKind.STRING && member.text !in allowed
                }
        }
    }

    private fun discriminator(schema: JsonNode): Set<String>? {
        schema.get("const")?.takeIf { it.isString }?.let { return setOf(it.stringValue()) }
        val list = schema.get("enum")
        if (list == null || !list.isArray || list.size() == 0) return null
        val values = list.values()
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

                    // `additionalItems` applies only beside an `items` array (or none at all)
                    items == null -> {
                        listOfNotNull(additional?.takeIf { it.isObject }).map(::scope)
                    }

                    else -> {
                        emptyList()
                    }
                }
            }
        }
    }

    private fun matches(
        pattern: String,
        name: String,
    ): Boolean {
        val compiled =
            index.patterns.getOrPut(pattern) {
                try {
                    Pattern.compile(pattern)
                } catch (_: PatternSyntaxException) {
                    NEVER
                }
            }
        return when (TimedRegex.find(compiled, name, MATCH_BUDGET_NANOS)) {
            MatchOutcome.MATCH -> {
                true
            }

            MatchOutcome.TIMED_OUT -> {
                index.patterns[pattern] = NEVER
                false
            }

            else -> {
                false
            }
        }
    }

    private companion object {
        const val MAX_DEPTH = 64
        const val MAX_LEAVES = 2000
        const val MATCH_BUDGET_NANOS = 30_000_000L
        val NEVER: Pattern = Pattern.compile("(?!)")
    }
}
