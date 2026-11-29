package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaStore
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * The raw JSON of one schema and of the files it references, with their `$id`s and `$anchor`s found once. Other
 * documents are read through [SchemaStore.texts] (bundle and cache, never the network). Thread-safe: the registry is
 * changed only under the lock.
 */
internal class SchemaIndex private constructor(
    private val store: SchemaStore,
    rootUri: String,
    rootTree: JsonNode,
) {
    private val lock = Any()
    private val registry = HashMap<String, SchemaScope>()
    private val failed = HashSet<String>()
    private var loaded = 0

    /** The compiled `patternProperties` regexes of this schema; one that ran out of its time budget is replaced by a never-matching one. */
    val patterns = ConcurrentHashMap<String, Pattern>()

    val rootScope: SchemaScope

    init {
        rootScope = register(SchemaResource(rootUri, rootTree))
    }

    /** The base [node] gives its own content: its `$id` resolved against [base] (a fragment-only `$id` changes nothing). */
    fun effectiveBase(
        base: String,
        node: JsonNode,
        resource: SchemaResource,
    ): String {
        val id = idOf(node, resource.legacy) ?: return base
        return if (id.startsWith("#")) base else resolveUri(base, id) ?: base
    }

    /**
     * The schema a `$ref` names, seen from a node with the effective [base] in [from]: `$id` addresses (also nested
     * ones), `$anchor`s, `#/pointer` fragments and relative files. Null when it cannot be found.
     */
    fun resolveRef(
        base: String,
        ref: String,
        from: SchemaResource,
    ): SchemaScope? {
        val hash = ref.indexOf('#')
        val uriPart = if (hash < 0) ref else ref.substring(0, hash)
        val fragment = if (hash < 0) "" else ref.substring(hash + 1)
        val absolute = if (uriPart.isEmpty()) strip(base) else strip(resolveUri(base, uriPart) ?: return null)
        val target =
            synchronized(lock) { registry[absolute] ?: if (uriPart.isEmpty()) null else load(absolute, from, uriPart) }
                ?: return null
        return when {
            fragment.isEmpty() -> target
            fragment.startsWith("/") -> pointer(target, fragment)
            else -> synchronized(lock) { registry["$absolute#$fragment"] }
        }
    }

    private fun pointer(
        target: SchemaScope,
        fragment: String,
    ): SchemaScope? {
        var node: JsonNode = target.node
        for (raw in fragment.substring(1).split('/')) {
            val token = decode(raw)
            node = (if (node.isArray) token.toIntOrNull()?.let { node.get(it) } else node.get(token)) ?: return null
        }
        return SchemaScope(node, target.base, target.resource)
    }

    private fun decode(raw: String): String {
        val percent =
            try {
                URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                raw
            }
        return percent.replace("~1", "/").replace("~0", "~")
    }

    // Call under the lock.
    private fun load(
        absolute: String,
        from: SchemaResource,
        uriPart: String,
    ): SchemaScope? {
        val candidates = listOfNotNull(absolute, resolveUri(from.uri, uriPart)?.let(::strip)).distinct()
        for (candidate in candidates) {
            registry[candidate]?.let {
                registry[absolute] = it
                return it
            }
            if (candidate in failed || loaded >= MAX_FILES) continue
            val tree = store.texts.read(candidate)?.let(::parse)
            if (tree == null) {
                failed += candidate
                continue
            }
            loaded++
            val scope = register(SchemaResource(candidate, tree))
            registry[absolute] = scope
            return scope
        }
        return null
    }

    /** A node of the scan: [names] when it is a map from names to schemas, not a schema (`properties`, `$defs`, ...). */
    private data class Scan(
        val node: JsonNode,
        val base: String,
        val names: Boolean,
    )

    // Call under the lock, or from the constructor.
    private fun register(resource: SchemaResource): SchemaScope {
        val rootScope = SchemaScope(resource.root, resource.uri, resource)
        registry.putIfAbsent(strip(resource.uri), rootScope)
        val stack = ArrayDeque<Scan>()
        stack.add(Scan(resource.root, resource.uri, false))
        while (stack.isNotEmpty()) {
            val (node, base, names) = stack.removeLast()
            if (node.isArray || names) {
                node.values().forEach { if (it.isContainer) stack.add(Scan(it, base, false)) }
                continue
            }
            val own = SchemaScope(node, base, resource)
            var inner = base
            val id = idOf(node, resource.legacy)
            if (id != null && id.startsWith("#")) {
                registry.putIfAbsent(strip(base) + id, own)
            } else if (id != null) {
                resolveUri(base, id)?.let {
                    inner = it
                    registry.putIfAbsent(strip(it), own)
                }
            }
            for (key in ANCHORS) {
                node
                    .get(key)
                    ?.takeIf { it.isString }
                    ?.let { registry.putIfAbsent(strip(inner) + "#" + it.stringValue(), own) }
            }
            // what lies below a data keyword is a value of the instance, not a schema
            for ((key, value) in node.properties()) {
                if (value.isContainer && key !in DATA) stack.add(Scan(value, inner, key in NAME_MAPS))
            }
        }
        return rootScope
    }

    companion object {
        private const val MAX_FILES = 100
        private val ANCHORS = listOf("\$anchor", "\$dynamicAnchor")
        private val ID_KEYS = listOf("\$id", "id")
        private val DATA = setOf("enum", "const", "default", "examples")
        private val NAME_MAPS =
            setOf("properties", "patternProperties", "\$defs", "definitions", "dependentSchemas", "dependencies")

        /** The `$id` of a schema node, or, in a [legacy] resource, its `id` (draft-04); null when it is no string. */
        private fun idOf(
            node: JsonNode,
            legacy: Boolean,
        ): String? {
            for (key in if (legacy) ID_KEYS else ID_KEYS.take(1)) {
                val id = node.get(key)
                if (id != null && id.isString) return id.stringValue()
            }
            return null
        }

        private val mapper = JsonMapper()

        /** The index of [text] (the schema of [uri]), or null when it is no JSON object. */
        fun of(
            store: SchemaStore,
            uri: String,
            text: String,
        ): SchemaIndex? = parse(text)?.takeIf { it.isObject }?.let { SchemaIndex(store, uri, it) }

        private fun parse(text: String): JsonNode? =
            try {
                mapper.readTree(text)
            } catch (_: tools.jackson.core.JacksonException) {
                null
            }

        private fun strip(uri: String) = uri.substringBefore('#')

        /** [part] resolved against [base]; null for an opaque base (`urn:`) and a part that is no URI. */
        fun resolveUri(
            base: String,
            part: String,
        ): String? =
            try {
                val target = URI(part)
                when {
                    target.isAbsolute -> target.toString()
                    URI(base).isOpaque -> null
                    else -> URI(base).resolve(target).toString()
                }
            } catch (_: URISyntaxException) {
                null
            }
    }
}
