package dev.sluide.jsonyaml

/** One step of the path from a document's root to a node. */
sealed interface PathSegment {
    /** An object member; [isString] is false for a YAML collection or alias key ([name] is `?` or `*a` then). */
    data class Key(
        val name: String,
        val isString: Boolean = true,
    ) : PathSegment

    /** An array or sequence item. */
    data class Index(
        val index: Int,
    ) : PathSegment
}
