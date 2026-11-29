package dev.sluide.jsonyaml

import org.yaml.snakeyaml.error.YAMLException

/** An anchor definition `&name`; [nameStart] to [nameEnd] is the name without the `&`, [document] counts from 0. */
data class YamlAnchor(
    val name: String,
    val nameStart: Int,
    val nameEnd: Int,
    val nodeStart: Int,
    val nodeEnd: Int,
    val document: Int,
)

/** An alias `*name`; [nameStart] to [nameEnd] is the name without the `*`; [anchor] indexes the anchors, or null. */
data class YamlAliasRef(
    val name: String,
    val nameStart: Int,
    val nameEnd: Int,
    val anchor: Int?,
    val document: Int,
)

/** The anchors and aliases of a YAML text in text order. */
class YamlAnchorIndex(
    val anchors: List<YamlAnchor>,
    val aliases: List<YamlAliasRef>,
    val complete: Boolean,
) {
    private val usages: List<List<YamlAliasRef>> by lazy {
        val lists = List(anchors.size) { ArrayList<YamlAliasRef>() }
        for (alias in aliases) alias.anchor?.let { lists[it].add(alias) }
        lists
    }

    /** The anchor whose `&`, name or end is at [offset], as an index into [anchors]. */
    fun anchorAt(offset: Int): Int? = spanAt(anchors.size, offset, { anchors[it].nameStart }, { anchors[it].nameEnd })

    /** The alias whose `*`, name or end is at [offset], as an index into [aliases]. */
    fun aliasAt(offset: Int): Int? = spanAt(aliases.size, offset, { aliases[it].nameStart }, { aliases[it].nameEnd })

    /** The aliases bound to the anchor at index [anchor], in text order. */
    fun usagesOf(anchor: Int): List<YamlAliasRef> = usages.getOrElse(anchor) { emptyList() }

    /** Of [size] entries in text order, the one with `[start - 1, end]` around [offset] (the sign counts). */
    private inline fun spanAt(
        size: Int,
        offset: Int,
        start: (Int) -> Int,
        end: (Int) -> Int,
    ): Int? {
        var low = 0
        var high = size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (start(mid) - 1 <= offset) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return if (found >= 0 && offset <= end(found)) found else null
    }
}

/** Where an alias may be completed: the name part to replace, what was typed, the anchors in reach. */
data class AliasPlace(
    val replaceStart: Int,
    val replaceEnd: Int,
    val prefix: String,
    val anchors: List<YamlAnchor>,
)

object YamlAnchors {
    private const val CANCEL_INTERVAL = 1024

    fun index(
        text: String,
        cancelled: () -> Boolean,
    ): YamlAnchorIndex? {
        val walk = YamlAnchorWalk(text, YamlOffsets(text))
        var complete = true
        try {
            var events = 0
            while (true) {
                val event = walk.parser.event ?: break
                if (++events % CANCEL_INTERVAL == 0 && cancelled()) return null
                if (!walk.accept(event)) {
                    complete = false
                    break
                }
            }
        } catch (_: YAMLException) {
            complete = false
        } catch (_: NumberFormatException) {
            // an escape cut off at the end of the text, or a \U above 7FFFFFFF (see YamlChecks)
            complete = false
        }
        return walk.result(complete)
    }

    private const val FLOW_INDICATORS = "[]{},"

    /** Characters SnakeYAML's scanner refuses in an anchor or alias name (besides white space and flow indicators). */
    private const val REFUSED = "/.*&:"

    private fun isBlank(c: Char) = c.isWhitespace() || c == '\u0085'

    /** Why [name] cannot be an anchor name (and the alias's), or null when SnakeYAML takes it. */
    fun nameError(name: String): String? =
        when {
            name.isEmpty() -> "The name is empty."
            name.any(::isBlank) -> "An anchor name cannot contain white space."
            name.any { it in FLOW_INDICATORS } -> "An anchor name cannot contain [ ] { } or a comma."
            name.any { it in REFUSED } -> "An anchor name cannot contain / . * & or a colon."
            else -> null
        }

    fun aliasPlace(
        text: String,
        caret: Int,
        index: YamlAnchorIndex,
    ): AliasPlace? = null
}
