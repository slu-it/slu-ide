package dev.sluide.jsonyaml

import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.reader.StreamReader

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

    /**
     * The anchors and aliases of [text] in one event pass; null when [cancelled] says so, and `complete = false` with
     * what the parse reached before a syntax error.
     */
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

    /** SnakeYAML's blanks and line breaks (its `NULL_BL_T_LINEBR` without the NUL, which is unprintable). */
    private fun isBlank(c: Char) =
        c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\u0085' ||
            c == '\u2028' || c == '\u2029'

    /** Why [name] cannot be an anchor name (and the alias's), or null when SnakeYAML takes it. */
    fun nameError(name: String): String? =
        when {
            name.isEmpty() -> {
                "The name is empty."
            }

            name.any(::isBlank) -> {
                "An anchor name cannot contain white space."
            }

            name.any { it in FLOW_INDICATORS } -> {
                "An anchor name cannot contain [ ] { } or a comma."
            }

            name.any { it in REFUSED } -> {
                "An anchor name cannot contain / . * & or a colon."
            }

            !name.codePoints().allMatch(StreamReader::isPrintable) -> {
                "An anchor name cannot contain control or unprintable characters."
            }

            else -> {
                null
            }
        }

    /**
     * Whether [c] is a character of an anchor or alias name as SnakeYAML's scanner reads it: a name ends at a blank or
     * break and at `:,[]{}/.*&`, and NUL is none.
     */
    private fun isNameChar(c: Char) = c != '\u0000' && !isBlank(c) && c !in FLOW_INDICATORS && c !in REFUSED

    /**
     * The `*` of the alias name that [caret] is in or right after. Whether an alias can start there (after `: `, `- `,
     * `[`, `{`, `,`, white space or at a line start, and not in a comment or a scalar) is for the scanner to say.
     */
    private fun starBefore(
        text: String,
        caret: Int,
    ): Int? {
        var i = caret
        while (i > 0 && isNameChar(text[i - 1])) i--
        return if (i > 0 && text[i - 1] == '*') i - 1 else null
    }

    /**
     * Whether [caret] is right after a `*` and the name characters typed behind it, the only place an alias is started
     * (a cheap check on the text before the caret; [aliasPlace] decides the rest). False for a caret outside the text.
     */
    fun startsAlias(
        text: String,
        caret: Int,
    ): Boolean = caret in 0..text.length && starBefore(text, caret) != null

    private fun isLineBreak(c: Char) = c == '\n' || c == '\r' || c == '\u0085' || c == '\u2028' || c == '\u2029'

    /** An anchor the index did not reach: its node is taken to end with its line. */
    private fun unparsed(
        text: String,
        token: TokenAnchor,
    ): YamlAnchor {
        var end = token.nameEnd
        while (end < text.length && !isLineBreak(text[end])) end++
        return YamlAnchor(token.name, token.nameStart, token.nameEnd, token.nameStart - 1, end, token.document)
    }

    /**
     * The place of a started alias at [caret] (after `*` and the name typed so far): the name part to replace and the
     * anchors above it in its document, the nearest definition of each name, in text order.
     */
    fun aliasPlace(
        text: String,
        caret: Int,
        index: YamlAnchorIndex,
    ): AliasPlace? {
        if (caret > text.length) return null
        val star = starBefore(text, caret) ?: return null
        var end = caret
        while (end < text.length && isNameChar(text[end])) end++
        val tokens = YamlAliasTokens.anchorsAbove(text, star) ?: return null
        val nearest = HashMap<String, YamlAnchor>()
        for (token in tokens) {
            val known = index.anchors.binarySearchBy(token.nameStart) { it.nameStart }
            nearest[token.name] = if (known >= 0) index.anchors[known] else unparsed(text, token)
        }
        return AliasPlace(star + 1, end, text.substring(star + 1, caret), nearest.values.sortedBy { it.nameStart })
    }
}
