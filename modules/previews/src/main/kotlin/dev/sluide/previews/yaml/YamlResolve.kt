package dev.sluide.previews.yaml

import org.yaml.snakeyaml.DumperOptions.ScalarStyle
import org.yaml.snakeyaml.nodes.NodeId
import org.yaml.snakeyaml.nodes.Tag
import org.yaml.snakeyaml.resolver.Resolver
import java.util.Collections
import java.util.IdentityHashMap

/**
 * The resolved view of YAML (ADR 0079): aliases replaced by copies of their anchored nodes and `<<` merges applied,
 * built from the preview model without composing a graph. Every node it makes, every alias of a merge it looks at and
 * every merged entry it leaves out counts against a node budget, and the text of copied scalars, keys and notes against
 * a character budget ([MAX_CHARS]), so a YAML bomb ends at a cap before its expansion exists. Once a cap is hit
 * everything stops.
 *
 * - An alias binds to the nearest definition of its name before it in the same document; an alias without one stays
 *   as written.
 * - An alias inside the node it refers to (directly or through other aliases) stays an alias, [YamlAlias.recursive].
 * - A `<<` key (plain, no tag) whose value is an alias of a mapping, or a sequence of such aliases, is replaced by the
 *   entries of those mappings (their own merges applied): local keys win, earlier mappings win over later ones, keys
 *   that are overridden are left out (keys are the same by tag and text, as in SnakeYAML's composer). Any other `<<`
 *   entry stays as written, its value too.
 * - Copies are flagged ([YamlNode.copied], [YamlEntry.copied]), the top of a copy knows its alias
 *   ([YamlNode.origin], [YamlEntry.origin]); they sit at the line and offset of that alias and do not repeat the
 *   anchor. Alias keys are not replaced.
 * - Merging counts as nesting, like collections do, up to [YamlParser.MAX_DEPTH].
 */
internal object YamlResolve {
    /** The most characters of copied scalars, keys and notes a resolved page holds, besides the node cap. */
    const val MAX_CHARS = 10_000_000

    /** The documents of [parsed] resolved within [budget] nodes and [chars] characters, all documents together. */
    fun resolve(
        parsed: ParsedYaml,
        budget: Int,
        chars: Int = MAX_CHARS,
    ): ParsedYaml {
        val run = Run(budget, chars)
        val documents = ArrayList<YamlDocument>()
        for (document in parsed.documents) {
            if (run.stopped) break
            documents += run.document(document)
        }
        return ParsedYaml(documents, parsed.error ?: run.error, parsed.truncated || run.truncated)
    }

    /** The characters of the `from *` that starts a note. */
    private const val NOTE = 6

    /** Where a copy sits: the place of the alias that asked for it. */
    private class Pos(
        val line: Int,
        val offset: Int,
        val itemStart: Int,
    ) {
        constructor(alias: YamlAlias) : this(alias.line, alias.offset, alias.itemStart)
    }

    /** The keys of the mappings a merge has to leave to their local entries, innermost last. */
    private class Blocked(
        val keys: Set<String>,
        val outer: Blocked?,
    ) {
        fun has(key: String): Boolean {
            var at: Blocked? = this
            while (at != null) {
                if (key in at.keys) return true
                at = at.outer
            }
            return false
        }
    }

    private class Run(
        private var left: Int,
        private var charsLeft: Int,
    ) {
        var truncated = false
        var error: String? = null
        val stopped get() = truncated || error != null

        private val resolver = Resolver()

        private val tooDeep = "Resolved view nested deeper than ${YamlParser.MAX_DEPTH} levels"

        /** Whether the value being copied stays as written: no alias in it is replaced. */
        private var literal = false

        private var bindings = IdentityHashMap<YamlAlias, YamlNode>()

        /** The anchored nodes being expanded, in the document or as copies. */
        private val active: MutableSet<YamlNode> = Collections.newSetFromMap(IdentityHashMap())

        fun document(source: YamlDocument): YamlDocument {
            bindings = bind(source)
            val out = YamlDocument(source.directives, source.explicit, source.line)
            out.root = source.root?.let { node(it, null, 0) }
            return out
        }

        private fun bind(document: YamlDocument): IdentityHashMap<YamlAlias, YamlNode> {
            val defined = HashMap<String, YamlNode>()
            val bound = IdentityHashMap<YamlAlias, YamlNode>()

            fun visit(node: YamlNode) {
                anchor(node)?.let { defined[it] = node }
                when (node) {
                    is YamlAlias -> {
                        defined[node.name]?.let { bound[node] = it }
                    }

                    is YamlMapping -> {
                        for (entry in node.entries) {
                            visit(entry.key)
                            entry.value?.let(::visit)
                        }
                    }

                    is YamlSequence -> {
                        node.items.forEach(::visit)
                    }

                    is YamlScalar -> {}
                }
            }
            document.root?.let(::visit)
            return bound
        }

        private fun anchor(node: YamlNode): String? = node.properties.firstOrNull { it.startsWith("&") }?.substring(1)

        /** Takes one node from the budget; false (and the cut) when none is left. */
        private fun charge(): Boolean {
            if (left <= 0) {
                truncated = true
                return false
            }
            left--
            return true
        }

        /** Takes [count] characters from the budget; false (and the cut) when they are not left. */
        private fun chars(count: Int): Boolean {
            if (count > charsLeft) {
                truncated = true
                return false
            }
            charsLeft -= count
            return true
        }

        private fun properties(
            node: YamlNode,
            pos: Pos?,
        ) = if (pos == null) node.properties else node.properties.filterNot { it.startsWith("&") }

        /** [source] as it reads here: a copy if [pos] is set; `null` once the budget or the depth ran out. */
        private fun node(
            source: YamlNode,
            pos: Pos?,
            depth: Int,
        ): YamlNode? {
            if (stopped) return null
            if (source is YamlAlias) return alias(source, pos, depth)
            val isCollection = source is YamlMapping || source is YamlSequence
            if (isCollection && depth >= YamlParser.MAX_DEPTH) {
                error = tooDeep
                return null
            }
            if (!charge()) return null
            if (pos != null && source is YamlScalar && !chars(text(source))) return null
            active += source
            val line = pos?.line ?: source.line
            val offset = pos?.offset ?: source.offset
            val out =
                when (source) {
                    is YamlScalar -> {
                        YamlScalar(
                            properties(source, pos),
                            line,
                            offset,
                            source.style,
                            source.value,
                            source.lines,
                            source.breaks,
                            pos?.line ?: source.valueLine,
                        )
                    }

                    is YamlMapping -> {
                        YamlMapping(properties(source, pos), line, offset).also {
                            fill(source, it, pos, depth + 1, Blocked(emptySet(), null), HashSet(), null)
                        }
                    }

                    is YamlSequence -> {
                        YamlSequence(properties(source, pos), line, offset, source.dashColumn).also {
                            for (item in source.items) node(item, pos, depth + 1)?.let(it.items::add)
                        }
                    }

                    // Handled above.
                    is YamlAlias -> {
                        source
                    }
                }
            active -= source
            out.itemStart = pos?.itemStart ?: source.itemStart
            out.copied = pos != null
            return out
        }

        /** The characters a copy of [scalar] adds to the page. */
        private fun text(scalar: YamlScalar) =
            scalar.lines.sumOf { it.length } + scalar.properties.filterNot { it.startsWith("&") }.sumOf { it.length }

        /** An alias that stays one (nothing to copy, or recursive), counted as a node. */
        private fun keep(
            source: YamlAlias,
            pos: Pos?,
        ): YamlAlias? {
            if (!charge()) return null
            if (pos != null && !chars(source.name.length + 1)) return null
            val out = YamlAlias(source.name, pos?.line ?: source.line, pos?.offset ?: source.offset)
            out.recursive = bindings[source] in active
            out.itemStart = pos?.itemStart ?: source.itemStart
            out.copied = pos != null
            return out
        }

        private fun alias(
            source: YamlAlias,
            pos: Pos?,
            depth: Int,
        ): YamlNode? {
            val target = bindings[source]
            if (literal || target == null || target in active) return keep(source, pos)
            chars(source.name.length + NOTE)
            val copy = node(target, pos ?: Pos(source), depth) ?: return null
            copy.origin = source.name
            return copy
        }

        /**
         * Adds the entries of [source] to [out]; [depth] is that of the entries' nodes. With [merging] set (the name of
         * the alias the entries come by) they are merged in: left out where [blocked] or [seen] has their key.
         */
        private fun fill(
            source: YamlMapping,
            out: YamlMapping,
            pos: Pos?,
            depth: Int,
            blocked: Blocked,
            seen: MutableSet<String>,
            merging: String?,
        ) {
            val own by lazy {
                Blocked(source.entries.filterNot { isMergeKey(it.key) }.mapNotNullTo(HashSet(), ::keyId), blocked)
            }
            for (entry in source.entries) {
                if (stopped) return
                val sources = if (isMergeKey(entry.key)) mergeSources(entry.value) else null
                if (sources != null) {
                    for ((alias, target) in sources) {
                        if (depth >= YamlParser.MAX_DEPTH) {
                            error = tooDeep
                            return
                        }
                        active += target
                        fill(target, out, pos ?: Pos(alias), depth + 1, own, seen, merging ?: alias.name)
                        active -= target
                    }
                    continue
                }
                if (merging != null) {
                    val id = keyId(entry)
                    if (id != null && (blocked.has(id) || !seen.add(id))) {
                        // A left-out entry costs as much as a copied one: a merge of a big mapping is bounded too; the
                        // next entry sees the cut.
                        charge()
                        continue
                    }
                }
                if (merging != null) chars(merging.length + NOTE)
                out.entries += entry(entry, pos, depth, merging) ?: return
            }
        }

        private fun entry(
            source: YamlEntry,
            pos: Pos?,
            depth: Int,
            origin: String?,
        ): YamlEntry? {
            // The paths of the folds under a copied key repeat it once per level. A cut that this makes stops the next node.
            if (pos != null && source.key is YamlScalar) chars(text(source.key) * depth)
            val key =
                (if (source.key is YamlAlias) keep(source.key, pos) else node(source.key, pos, depth)) ?: return null
            val out = YamlEntry(key)
            out.copied = pos != null
            out.origin = origin
            // A `<<` that reached here is no merge: its value stays as written, aliases in it too.
            val wasLiteral = literal
            if (isMergeKey(source.key)) literal = true
            out.value = source.value?.let { node(it, pos, depth) }
            literal = wasLiteral
            return out
        }

        private fun isMergeKey(key: YamlNode) =
            key is YamlScalar && key.style == ScalarStyle.PLAIN && key.value == "<<" &&
                key.properties.none { it.startsWith("!") }

        /**
         * The aliases of a `<<` value with their mappings, in order, recursive ones left out; `null` if it is no merge:
         * not an alias of a mapping, or a sequence that is not only that (or is empty), or a lone recursive alias.
         * Looking at each alias costs a node.
         */
        private fun mergeSources(value: YamlNode?): List<Pair<YamlAlias, YamlMapping>>? {
            val items =
                when (value) {
                    is YamlAlias -> listOf(value)
                    is YamlSequence -> value.items
                    else -> return null
                }
            if (items.isEmpty()) return null
            val sources = ArrayList<Pair<YamlAlias, YamlMapping>>()
            for (item in items) {
                if (!charge()) return null
                if (item !is YamlAlias) return null
                sources += item to (bindings[item] as? YamlMapping ?: return null)
            }
            if (value is YamlAlias && sources.single().second in active) return null
            return sources.filter { it.second !in active }
        }

        /**
         * What a key counts as for overriding, as in SnakeYAML's composer: its tag (as written, or the one its plain
         * text resolves to, or `str` if quoted) and its text; no other key than a scalar has one. A written value is not
         * canonicalised: `0x1F` and `31` are different keys.
         */
        private fun keyId(entry: YamlEntry): String? {
            val key = entry.key
            if (key !is YamlScalar) return null
            val written = key.properties.firstOrNull { it.startsWith("!") }
            val tag =
                if (written != null) {
                    tagName(written)
                } else if (key.style == ScalarStyle.PLAIN) {
                    resolver.resolve(NodeId.scalar, key.value, true).value
                } else {
                    Tag.STR.value
                }
            return tag + " " + key.value
        }

        /** The full name of a tag as written: `!!str`, `!<tag:yaml.org,2002:str>` and `!local`. */
        private fun tagName(written: String): String =
            when {
                written.startsWith("!!") -> Tag.PREFIX + written.removePrefix("!!")
                written.startsWith("!<") -> written.substring(2, written.length - 1)
                else -> written
            }
    }
}
