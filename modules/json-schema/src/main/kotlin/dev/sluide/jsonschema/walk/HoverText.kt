package dev.sluide.jsonschema.walk

import dev.sluide.jsonyaml.JsonArray
import dev.sluide.jsonyaml.JsonObject
import dev.sluide.jsonyaml.JsonValue
import dev.sluide.jsonyaml.PathSegment
import tools.jackson.databind.JsonNode

/** The path of the key or value at an offset, and the Markdown of a hover. */
internal object HoverText {
    private const val MAX_ALLOWED = 20
    private val MARKDOWN = Regex("[\\\\`*_\\[\\]<>]")

    /**
     * The path of the innermost member key, member value or item that holds [offset]. An offset on the space or the
     * braces of a container gives the path of that container; outside [root] it gives null.
     */
    fun pathAt(
        root: JsonValue,
        offset: Int,
    ): List<PathSegment>? {
        if (offset < root.start || offset >= root.end) return null
        val path = ArrayList<PathSegment>()
        var node: JsonValue = root
        while (true) {
            val next: JsonValue =
                when (val current = node) {
                    is JsonObject -> {
                        val member =
                            current.members.firstOrNull {
                                offset in it.keyStart until it.keyEnd ||
                                    offset in it.value.start until it.value.end
                            }
                        if (member == null) return path
                        path += PathSegment.Key(member.key)
                        // The offset is in the key or in the value, and a key comes first.
                        if (offset < member.value.start) return path
                        member.value
                    }

                    is JsonArray -> {
                        val index = current.items.indexOfFirst { offset in it.start until it.end }
                        if (index < 0) return path
                        path += PathSegment.Index(index)
                        current.items[index]
                    }

                    else -> {
                        return path
                    }
                }
            node = next
        }
    }

    /**
     * Markdown: the title in bold (else the nearest key), the description, `Type:`, `Default:`, `Allowed:` (the first
     * 20) and `Schema: <name>`. Null when [scopes] say nothing.
     */
    fun markdown(
        scopes: List<SchemaScope>,
        path: List<PathSegment>,
        schemaName: String,
    ): String? {
        val title = SchemaFacts.title(scopes)
        val key = path.filterIsInstance<PathSegment.Key>().lastOrNull()?.name
        val parts = ArrayList<String>()
        val description = SchemaFacts.description(scopes)
        // The root's type alone ("object") says nothing.
        if (path.isEmpty() && title == null && description == null) return null
        description?.let { parts += it }
        SchemaFacts.detail(scopes)?.let { parts += "Type: $it" }
        SchemaFacts.default(scopes)?.let { parts += "Default: ${plain(it)}" }
        val allowed = SchemaFacts.allowed(scopes).map { plain(it.node) }
        if (allowed.isNotEmpty()) {
            val more = if (allowed.size > MAX_ALLOWED) ", …" else ""
            parts += "Allowed: " + allowed.take(MAX_ALLOWED).joinToString(", ") + more
        }
        if (title == null && parts.isEmpty()) return null
        val bold = (title ?: key)?.let { "**${it.replace(MARKDOWN, "\\\\$0")}**" }
        return (listOfNotNull(bold) + parts + "Schema: $schemaName").joinToString("\n\n")
    }

    private fun plain(node: JsonNode) = if (node.isString) node.stringValue() else Literals.json(node)
}
