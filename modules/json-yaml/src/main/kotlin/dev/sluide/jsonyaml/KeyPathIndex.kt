package dev.sluide.jsonyaml

/** The node at an offset: [segments] from the root, and where each ancestor can be jumped to. */
data class KeyPathAt(
    val segments: List<PathSegment>,
    /**
     * Per segment: the offset of that ancestor's key (a member), its `-` (an item of a YAML block sequence) or its
     * value start (any other item).
     */
    val jumpOffsets: List<Int>,
    /** The value start of the document's root. */
    val rootOffset: Int,
    /**
     * The 0-based YAML document, or the physical 0-based line of JSON Lines (blank lines counted, unlike
     * [KeyPathIndex.documents]); 0 for plain JSON.
     */
    val document: Int,
)

sealed interface KeyPathFind {
    data class Found(
        val offset: Int,
    ) : KeyPathFind

    data class NotFound(
        val message: String,
    ) : KeyPathFind
}

/**
 * Every node of a text with its path. Immutable; built by [KeyPaths] over a [NodeTable] that a builder filled, with
 * [keyOf] naming the member nodes (the table keeps offsets only).
 */
class KeyPathIndex internal constructor(
    private val table: NodeTable,
    private val docs: Documents,
    private val keyOf: (Int) -> PathSegment.Key,
) {
    /**
     * The YAML documents, the non-blank lines of JSON Lines (so not the largest [KeyPathAt.document] + 1 when there
     * are blank lines), 1 for plain JSON; 0 for a blank text.
     */
    val documents: Int get() = docs.size

    /** The innermost node whose range holds [offset] (ends included), or null outside every value. */
    fun at(offset: Int): KeyPathAt? {
        var node = table.lastStartingAtOrBefore(offset)
        while (node >= 0 && table.end(node) < offset) node = table.parent(node)
        if (node < 0) return null
        val segments = ArrayList<PathSegment>()
        val jumps = ArrayList<Int>()
        var top = node
        while (table.parent(top) >= 0) {
            segments.add(segment(top))
            jumps.add(table.start(top))
            top = table.parent(top)
        }
        segments.reverse()
        jumps.reverse()
        return KeyPathAt(segments, jumps, table.start(top), docs.line(docs.nearest(offset)))
    }

    /**
     * The names of the string keys of the other members of the object that holds the member starting at [offset]
     * (its own key is left out); empty when no member starts there or it has no parent.
     */
    internal fun siblingKeys(offset: Int): Set<String> {
        val member = table.lastStartingAtOrBefore(offset)
        if (member < 0 || table.start(member) != offset || !table.hasKey(member)) return emptySet()
        val parent = table.parent(member)
        if (parent < 0) return emptySet()
        val keys = HashSet<String>()
        var node = parent + 1
        val limit = table.subtreeEnd(parent)
        while (node < limit) {
            if (node != member && table.hasKey(node)) keyOf(node).let { if (it.isString) keys.add(it.name) }
            node = table.subtreeEnd(node)
        }
        return keys
    }

    /** Looks [query] up in the document that holds [near], or the nearest one before it. */
    fun find(
        query: String,
        near: Int,
    ): KeyPathFind {
        val path =
            when (val parsed = KeyPathQuery.parse(query)) {
                is ParsedQuery.Failure -> return KeyPathFind.NotFound(parsed.message)
                is ParsedQuery.Path -> parsed.segments
            }
        val document = docs.nearest(near)
        val root = if (document < 0) -1 else docs.root(document)
        if (root < 0) return KeyPathFind.NotFound("Not found: the document at the caret has no value")
        var node = root
        for (step in path) node = child(node, step) ?: return KeyPathFind.NotFound("Not found: ${step.label}")
        return KeyPathFind.Found(table.start(node))
    }

    private fun segment(node: Int): PathSegment =
        if (table.hasKey(node)) keyOf(node) else PathSegment.Index(table.index(node))

    private fun child(
        parent: Int,
        step: QuerySegment,
    ): Int? {
        var node = parent + 1
        val limit = table.subtreeEnd(parent)
        while (node < limit) {
            if (matches(node, step)) return node
            node = table.subtreeEnd(node)
        }
        return null
    }

    private fun matches(
        node: Int,
        step: QuerySegment,
    ): Boolean {
        val name = step.name
        return when {
            name == null -> table.index(node) == step.index
            table.hasKey(node) -> keyOf(node).let { it.isString && it.name == name }
            else -> step.pointerToken && table.index(node).toString() == name
        }
    }
}
