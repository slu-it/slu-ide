package dev.sluide.editors.asciidoc.editing

import dev.sluide.editors.asciidoc.highlight.AsciidocInlines
import dev.sluide.editors.core.HighlightSpan
import java.util.BitSet

/**
 * The words of the inline text of [AsciidocWordCounter]: [append] puts what of a stretch of [text] counts into [flow],
 * for [dev.sluide.editors.markupediting.WordRules]. Nothing is a word that Asciidoctor does not show: marks, anchors,
 * `{name}` references, URLs, the targets and the attributes after the label of macros, the ids of `<<id,label>>`.
 *
 * A mark goes only where the highlighter ([AsciidocInlines]) pairs it, as Asciidoctor does: an opening mark and its
 * closing one, doubled or single. One that pairs with none stays as text and ends the word (`a__b` and `snake_case`
 * are two and three words). `^x^` and `~x~` pair when no blank lies between them. The marks of a paragraph pair across
 * its lines: [endParagraph] forgets the open ones. Every mark goes into the flow, and [words] takes out those that
 * paired, once all pairs are known: a mark may pair with one on a later line. A role (`[.role]`, `[#id]`) goes with
 * the mark right after it if that pairs; else it is text, as in Asciidoctor. Everything else that ends a word becomes
 * a space. Linear: every scan stops at the character a name cannot hold, and a failed search is remembered.
 */
internal class AsciidocInlineWords(
    private val text: String,
    private val flow: StringBuilder,
) {
    /** The positions of the marks that pair; the highlighter's pairs are noted while it reads a stretch. */
    private val paired = BitSet()

    /**
     * The marks that [mark] put into the flow, by their positions in the text and in the flow: the flow follows the
     * text, so the n-th position of the one belongs to the n-th of the other.
     */
    private val marksInText = BitSet()
    private val marksInFlow = BitSet()

    /** The roles in the flow, each with the position of the mark after it in the text. */
    private val roles = ArrayList<Role>()

    private val spans = ArrayList<HighlightSpan>()
    private val marks =
        AsciidocInlines(text, spans) { start, end, length ->
            paired.set(start, start + length)
            paired.set(end - length, end)
        }

    /** The end of the last run, after a `name:`, that no `[` ended: no macro starts inside it. */
    private var unbracketedEnd = 0

    /** No `]` lies from here to there: a failed search for one is not repeated inside it. */
    private var closeMissFrom = Int.MAX_VALUE
    private var closeMissTo = -1

    /** The paragraph ends: the marks still open pair with nothing after it. */
    fun endParagraph() {
        marks.flush()
        // Only the spans after a mark still open are read again, and none is open now.
        spans.clear()
    }

    /** The flow without the marks that paired and the roles before them; after the last [append]. */
    fun words(): CharSequence {
        val gone = BitSet()
        var inText = marksInText.nextSetBit(0)
        var inFlow = marksInFlow.nextSetBit(0)
        while (inFlow >= 0) {
            if (paired[inText]) gone.set(inFlow)
            inText = marksInText.nextSetBit(inText + 1)
            inFlow = marksInFlow.nextSetBit(inFlow + 1)
        }
        for (role in roles) if (paired[role.mark]) gone.set(role.start, role.end)
        val words = StringBuilder()
        for (k in flow.indices) if (!gone[k]) words.append(flow[k])
        return words
    }

    /** Appends the words of the inline text [from] to [to] to the flow, and a space for its end. */
    fun append(
        from: Int,
        to: Int,
    ) {
        marks.feed(from, to)
        scan(from, to)
    }

    private fun scan(
        from: Int,
        to: Int,
    ) {
        var at = from
        while (at < to) {
            val c = text[at]
            at =
                when {
                    c == '^' || c == '~' -> script(c, at, to)
                    c in MARKS -> mark(c, at, to)
                    c == '\\' -> escaped(at, to)
                    c == '{' -> reference(at, to)
                    c == '[' -> bracket(at, to)
                    c == '<' && at + 1 < to && text[at + 1] == '<' -> xref(at + 2, to)
                    at == from || !text[at - 1].isLetterOrDigit() -> urlOrMacro(at, to)
                    else -> plain(c, at)
                }
        }
        flow.append(' ')
    }

    private fun plain(
        c: Char,
        at: Int,
    ): Int {
        flow.append(c)
        return at + 1
    }

    /** The run of [c] at [at], into the flow: [words] takes out the marks of it that pair. */
    private fun mark(
        c: Char,
        at: Int,
        to: Int,
    ): Int {
        var end = at
        while (end < to && text[end] == c) end++
        marksInText.set(at, end)
        marksInFlow.set(flow.length, flow.length + end - at)
        flow.append(text, at, end)
        return end
    }

    /** `^` or `~` at [at]: it goes, with the next one, if no blank and no [c] lies between them; else it is text. */
    private fun script(
        c: Char,
        at: Int,
        to: Int,
    ): Int {
        if (paired[at]) return at + 1
        var close = at + 1
        while (close < to && text[close] != c && !text[close].isWhitespace()) close++
        if (close > at + 1 && close < to && text[close] == c) {
            paired.set(at)
            paired.set(close)
        } else {
            flow.append(c)
        }
        return at + 1
    }

    /** A backslash escapes the next character, which stays. */
    private fun escaped(
        at: Int,
        to: Int,
    ): Int {
        if (at + 1 < to) flow.append(text[at + 1])
        return at + 2
    }

    /** `{name}` is skipped; a `{` that starts none stays. */
    private fun reference(
        at: Int,
        to: Int,
    ): Int {
        var j = at + 1
        while (j < to && (text[j].isLetterOrDigit() || text[j] == '-' || text[j] == '_')) j++
        if (j < to && text[j] == '}') {
            flow.append(' ')
            return j + 1
        }
        flow.append('{')
        return at + 1
    }

    /**
     * An anchor `[[id]]` (the id may hold a reference text after a comma) is skipped; a role `[#id]`, `[.role]` is text
     * that [words] takes out if the mark after it pairs; any other bracket ends a word.
     */
    private fun bracket(
        at: Int,
        to: Int,
    ): Int {
        val next = if (at + 1 < to) text[at + 1] else ' '
        if (next == '[') {
            var j = at + 2
            while (j < to && text[j] != ']' && text[j] != '[') j++
            if (j + 1 < to && text[j] == ']' && text[j + 1] == ']') {
                flow.append(' ')
                return j + 2
            }
        } else if (next == '#' || next == '.') {
            // As Asciidoctor's quote patterns: the role runs to the first `]`.
            val close = closeOf(at + 2, to)
            if (close >= 0) {
                roles += Role(flow.length, flow.length + close + 1 - at, close + 1)
                flow.append(text, at, close + 1)
                return close + 1
            }
        }
        flow.append(' ')
        return at + 1
    }

    /** `<<id,label>>`: the id is skipped, the label stays; [idStart] is after the `<<`. `<<` without `>>` is text. */
    private fun xref(
        idStart: Int,
        to: Int,
    ): Int {
        var end = idStart
        while (end < to && text[end] != '>' && text[end] != '<') end++
        if (idStart >= to || text[idStart].isWhitespace() || end + 1 >= to || text[end] != '>' ||
            text[end + 1] != '>'
        ) {
            flow.append("<<")
            return idStart
        }
        var comma = idStart
        while (comma < end && text[comma] != ',') comma++
        flow.append(' ')
        if (comma < end) scan(comma + 1, end)
        return end + 2
    }

    /** A bare URL or a macro at the start of a word [at] with its target skipped; [at] if there is none. */
    private fun urlOrMacro(
        at: Int,
        to: Int,
    ): Int {
        if (SCHEMES.any { text.startsWith(it, at) && at + it.length < to }) {
            var j = at
            while (j < to && !text[j].isWhitespace() && text[j] != '[' && text[j] != '<' && text[j] != '>') j++
            return macroText("link", j, to)
        }
        var nameEnd = at
        while (nameEnd < to && text[nameEnd].isLetter()) nameEnd++
        if (nameEnd < to && text[nameEnd] == ':' && text.substring(at, nameEnd) in MACROS) {
            var target = nameEnd
            // A target that started inside a run already scanned without a bracket ends at the same place.
            if (target >= unbracketedEnd) {
                while (target < to && !text[target].isWhitespace() && text[target] != '[') target++
                if (target < to && text[target] == '[') return macroText(text.substring(at, nameEnd), target, to)
                unbracketedEnd = target
            }
        }
        flow.append(text[at])
        return at + 1
    }

    /**
     * The text of the macro [name] in the brackets at [open], if there are any: the label is the text up to the first
     * attribute with a `=` (and for `mailto` up to the first comma); an image counts its first attribute only.
     * Returns where the macro ends.
     */
    private fun macroText(
        name: String,
        open: Int,
        to: Int,
    ): Int {
        if (open >= to || text[open] != '[') return open
        val from = open + 1
        val close = closeOf(from, to)
        if (close < 0) return open
        var comma = from
        while (comma < close && text[comma] != ',') comma++
        val end =
            if (name == "image" || hasEquals(from, close) || (name == "mailto" && comma < close)) comma else close
        if (!hasEquals(from, end)) scan(from, end)
        return close + 1
    }

    private fun hasEquals(
        from: Int,
        to: Int,
    ): Boolean {
        for (k in from until to) if (text[k] == '=') return true
        return false
    }

    /**
     * The first `]` from [from] to [to]; -1 if none. A `]` found ends the role or macro that searched, and the searches
     * inside a macro's label stop before it, so only a failed search is remembered.
     */
    private fun closeOf(
        from: Int,
        to: Int,
    ): Int {
        if (from >= closeMissFrom && to <= closeMissTo) return -1
        for (j in from until to) if (text[j] == ']') return j
        closeMissFrom = from
        closeMissTo = to
        return -1
    }

    /** A role from [start] to [end] in the flow, before the mark at [mark] in the text. */
    private class Role(
        val start: Int,
        val end: Int,
        val mark: Int,
    )

    private companion object {
        const val MARKS = "*_`#+"
        val SCHEMES = listOf("http://", "https://", "ftp://", "irc://", "file://")
        val MACROS =
            setOf(
                "link",
                "xref",
                "image",
                "mailto",
                "footnote",
                "kbd",
                "btn",
                "menu",
                "icon",
                "anchor",
                "pass",
                "stem",
                "latexmath",
                "asciimath",
            )
    }
}
