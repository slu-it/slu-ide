package dev.sluide.editors.markdown.checks

import dev.sluide.editors.markdown.editing.decodedLinkPath
import org.commonmark.node.Node

/** Where the destination of a link is written in the text: [start, end), the part inside `<…>` for that form. */
internal class RawDestination(
    val start: Int,
    val end: Int,
)

/** The offset where [node]'s source starts, none without source spans. */
internal fun sourceStart(node: Node): Int? = node.sourceSpans.firstOrNull()?.inputIndex

/** The offset after the end of [node]'s source, none without source spans. */
internal fun sourceEnd(node: Node): Int? = node.sourceSpans.lastOrNull()?.let { it.inputIndex + it.length }

/**
 * The destination of the inline link or image [node], `[label](destination "title")`, found after its label's closing
 * bracket: the label ends where its last child does (the bracket follows, at most after white space). A reference link
 * (`[label][ref]`) or an autolink has no `](` there, so none.
 */
internal fun inlineDestination(
    text: String,
    node: Node,
    image: Boolean,
): RawDestination? {
    val start = sourceStart(node) ?: return null
    val end = sourceEnd(node)?.coerceAtMost(text.length) ?: return null
    val close = skipGap(text, labelEnd(node) ?: (start + if (image) 2 else 1), end, node)
    if (close + 1 >= end || text[close] != ']' || text[close + 1] != '(') return null
    return scanDestination(text, close + 2, end, node)
}

/** Where the last of [node]'s children with a source ends (a line break may have none), none without any. */
private fun labelEnd(node: Node): Int? {
    var child = node.lastChild
    while (child != null) {
        sourceEnd(child)?.let { return it }
        child = child.previous
    }
    return null
}

/**
 * The first offset from [from] on that is neither white space nor outside [node]'s source, which is where a quote's or
 * list's marker at the start of a continued line stands; [limit] if there is none before it.
 */
private fun skipGap(
    text: String,
    from: Int,
    limit: Int,
    node: Node,
): Int {
    var i = from
    while (i < limit) {
        if (text[i].isWhitespace()) {
            i++
        } else if (node.sourceSpans.none { i >= it.inputIndex && i < it.inputIndex + it.length }) {
            i = node.sourceSpans.firstOrNull { it.inputIndex > i }?.inputIndex ?: return limit
        } else {
            return i
        }
    }
    return limit
}

/** The destination of the link reference definition [node], `[label]: destination "title"`. */
internal fun definitionDestination(
    text: String,
    node: Node,
): RawDestination? {
    val start = sourceStart(node) ?: return null
    val end = sourceEnd(node)?.coerceAtMost(text.length) ?: return null
    var i = start + 1
    while (i < end && text[i] != ']') i += if (text[i] == '\\') 2 else 1
    if (i + 1 >= end || text[i] != ']' || text[i + 1] != ':') return null
    return scanDestination(text, i + 2, end, node)
}

/**
 * The destination that starts at [from] after white space (and, where [node]'s source goes on in the next line, the
 * container markers before it, such as the `> ` of a quote), ending at [limit] at the latest: `<…>` up to the first
 * unescaped `>`, else up to white space or the `)` that closes no `(` of its own; a backslash escapes the next
 * character. None when there is no destination or the angle form is not closed.
 */
private fun scanDestination(
    text: String,
    from: Int,
    limit: Int,
    node: Node,
): RawDestination? {
    val i = skipGap(text, from, limit, node)
    if (i >= limit) return null
    if (text[i] == '<') {
        val start = i + 1
        var j = start
        while (j < limit && text[j] != '>') j += if (text[j] == '\\') 2 else 1
        return if (j < limit) RawDestination(start, j) else null
    }
    var depth = 0
    var j = i
    while (j < limit) {
        val c = text[j]
        if (c == '\\') {
            j += 2
            continue
        }
        if (c.isWhitespace()) break
        if (c == '(') {
            depth++
        } else if (c == ')') {
            if (depth == 0) break
            depth--
        }
        j++
    }
    return RawDestination(i, j.coerceAtMost(limit))
}

/** What a link destination leads to, as far as this check goes. */
internal sealed interface LinkTo {
    /** Not checked: other schemes, scheme-relative, empty. */
    data object Unchecked : LinkTo

    /** A place in the same document (`#fragment`, without the `#`). */
    data class Anchor(
        val fragment: String,
    ) : LinkTo

    /**
     * A file: [written] is the path as written (without query and fragment, `file:` kept), [path] what is looked up
     * (decoded, null when it does not decode; for a `file:` URI [absolute] says it is a path of the file system), [fragment] the anchor after `#`, if any.
     */
    data class Local(
        val written: String,
        val path: String?,
        val absolute: Boolean,
        val fragment: String?,
    ) : LinkTo
}

private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

/**
 * Sorts [destination] (as the parser decoded it): empty, `//…` and every scheme but `file:` are [LinkTo.Unchecked], a
 * leading `#` is an [LinkTo.Anchor], the rest is a [LinkTo.Local] without its `?query`, its path percent-decoded as
 * the preview does ([decodedLinkPath]; null where that fails).
 */
internal fun classify(destination: String): LinkTo {
    val link = destination.trim()
    if (link.isEmpty() || link.startsWith("//")) return LinkTo.Unchecked
    if (link.startsWith("#")) return LinkTo.Anchor(link.substring(1))
    val scheme = SCHEME.find(link)?.value
    val isFile = scheme.equals("file:", ignoreCase = true)
    if (scheme != null && !isFile) return LinkTo.Unchecked
    val hash = link.indexOf('#')
    val fragment = if (hash >= 0) link.substring(hash + 1) else null
    val beforeFragment = if (hash >= 0) link.substring(0, hash) else link
    val query = beforeFragment.indexOf('?')
    val written = if (query >= 0) beforeFragment.substring(0, query) else beforeFragment
    var path = if (isFile) written.substring(scheme?.length ?: 0) else written
    if (isFile && path.startsWith("//")) {
        // An authority (usually empty) up to the path.
        val slash = path.indexOf('/', 2)
        path = if (slash < 0) "" else path.substring(slash)
    }
    if (path.isEmpty()) return LinkTo.Unchecked
    return LinkTo.Local(written, decodedLinkPath(path), isFile && path.startsWith("/"), fragment)
}
