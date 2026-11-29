package dev.sluide.jsonyaml

import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.events.CollectionEndEvent
import org.yaml.snakeyaml.events.CollectionStartEvent
import org.yaml.snakeyaml.events.MappingStartEvent
import java.io.StringReader

/**
 * The completion place in YAML. The structure comes from SnakeYAML, not from guessing at indentation:
 * 1. The caret's line is read up to the caret on its own: indentation, `- ` markers, a comment (no place), an open
 *    quote, the first `key:` separator (a colon followed by white space).
 * 2. SnakeYAML's events of the text before the token tell whether the token stands in a flow collection and in which
 *    kind (the events come until the error at the end of that text); `{`, `[` and `,` before it, or a `:`, tell
 *    the role there (the last character before the token that is no white space or comment, across lines). In block
 *    context the line decides: after a `key:` it is a VALUE, an empty token behind `- ` is a VALUE, else a KEY.
 * 3. The text is patched: the token becomes a placeholder key (`PLACEHOLDER: 0`, or `{PLACEHOLDER: 0}` for a value),
 *    which is valid at that place in block and flow context. [KeyPaths.yaml] indexes the patched text; the place is
 *    the path of the member that starts at the placeholder, the keys are its siblings. When the placeholder is not a
 *    member there (text above the caret is broken, the line is part of a block scalar or a multi-line scalar, the
 *    indentation fits no mapping) there is no place.
 *
 * Limits: a syntax error above the caret line gives no place (what is behind the caret may be broken: nodes before
 * its error count, keys after it are not seen); a flow collection value is only recognised as a single word; a value
 * that starts with `[`, `{`, `|`, `>`, `&`, `*`, `!`, `%`, `@` or `?` and a caret right behind a colon give no place;
 * the rest of the caret's line behind the token stays as it is (`ke‸ foo` is read as `key: 0 foo`).
 */
internal object YamlCompletionPlaces {
    private const val PLACEHOLDER = "sluidePlaceholder"
    private const val INDICATORS = "[{|>&*!%@?"

    private class Scan(
        val comment: Boolean,
        val openQuote: Int,
        val separator: Int,
    )

    private enum class Context { BLOCK, FLOW_MAPPING, FLOW_SEQUENCE }

    private class Target(
        val role: CompletionPlace.Role,
        val start: Int,
        val quoted: Boolean,
        val indent: String,
        val flow: Boolean = false,
    )

    fun at(
        text: String,
        caret: Int,
    ): CompletionPlace? {
        if (caret < 0 || caret > text.length) return null
        val firstLine = lineStart(text, caret)
        // The first line starts after a byte order mark, so a replace range never takes it in.
        val lineStart =
            if (firstLine == 0 &&
                caret >= JsonLines.bomLength(text)
            ) {
                JsonLines.bomLength(text)
            } else {
                firstLine
            }
        var i = lineStart
        while (i < caret && (text[i] == ' ' || text[i] == '\t')) i++
        if (i == lineStart && isDocumentMarker(text, lineStart)) return null
        val indentEnd = i
        var dashes = 0
        var lastDash = -1
        while (i < caret && text[i] == '-' && (i + 1 == caret || isBlank(text[i + 1]))) {
            if (i + 1 == caret) return null
            dashes++
            lastDash = i
            i++
            while (i < caret && isBlank(text[i])) i++
        }
        val restStart = i
        val scan = scan(text, restStart, caret)
        if (scan.comment) return null
        val quoteStart = scan.openQuote
        val tokenZero = if (quoteStart >= 0) quoteStart else plainStart(text, caret, restStart)
        val target =
            when (val context = contextAt(text, tokenZero)) {
                Context.BLOCK -> blockTarget(text, caret, lineStart, restStart, dashes, lastDash, scan)
                else -> flowTarget(text, caret, tokenZero, quoteStart, context, lineStart, indentEnd)
            } ?: return null
        return placeOf(text, caret, target)
    }

    private fun blockTarget(
        text: String,
        caret: Int,
        lineStart: Int,
        restStart: Int,
        dashes: Int,
        lastDash: Int,
        scan: Scan,
    ): Target? {
        val quoteStart = scan.openQuote
        val separator = scan.separator
        // `? ` starts a complex key
        if (restStart < caret && text[restStart] == '?' && (restStart + 1 == caret || isBlank(text[restStart + 1]))) {
            return null
        }
        if (separator >= 0) {
            if (separator + 1 == caret) return null
            var value = separator + 1
            while (value < caret && isBlank(text[value])) value++
            val indent = " ".repeat(restStart - lineStart)
            if (value == caret) return Target(CompletionPlace.Role.VALUE, caret, false, indent)
            val first = text[value]
            if (first == '"' || first == '\'') {
                return if (quoteStart == value) Target(CompletionPlace.Role.VALUE, value, true, indent) else null
            }
            if (first in INDICATORS) return null
            return Target(CompletionPlace.Role.VALUE, value, false, indent)
        }
        if (quoteStart >= 0 && quoteStart != restStart) return null
        if (quoteStart < 0 && restStart < caret && (text[restStart] == '"' || text[restStart] == '\'')) return null
        if (restStart == caret && dashes > 0) {
            return Target(CompletionPlace.Role.VALUE, caret, false, " ".repeat(lastDash - lineStart))
        }
        return Target(CompletionPlace.Role.KEY, restStart, quoteStart >= 0, " ".repeat(restStart - lineStart))
    }

    private fun flowTarget(
        text: String,
        caret: Int,
        start: Int,
        quoteStart: Int,
        context: Context,
        lineStart: Int,
        indentEnd: Int,
    ): Target? {
        val role =
            when (lastSignificant(text, start)) {
                ':' -> {
                    CompletionPlace.Role.VALUE
                }

                '{', '[', ',' -> {
                    if (context == Context.FLOW_MAPPING ||
                        start < caret
                    ) {
                        CompletionPlace.Role.KEY
                    } else {
                        CompletionPlace.Role.VALUE
                    }
                }

                else -> {
                    return null
                }
            }
        return Target(role, start, quoteStart >= 0, text.substring(lineStart, indentEnd), flow = true)
    }

    private fun placeOf(
        text: String,
        caret: Int,
        target: Target,
    ): CompletionPlace? {
        val quote = if (target.quoted) text[target.start] else ' '
        var end = caret
        while (end < text.length && isPlain(text[end])) end++
        if (target.quoted && end < text.length && text[end] == quote) end++
        val key = target.role == CompletionPlace.Role.KEY
        val replacement =
            when {
                !key -> "{$PLACEHOLDER: 0}"
                colonFollows(text, end) -> PLACEHOLDER
                else -> "$PLACEHOLDER: 0"
            }
        val patched = text.substring(0, target.start) + replacement + text.substring(end)
        val marker = if (key) target.start else target.start + 1
        val index = KeyPaths.yaml(patched) ?: return null
        val found = index.at(marker) ?: return null
        if (found.jumpOffsets.lastOrNull() != marker) return null
        val keys = index.siblingKeys(marker)
        return CompletionPlace(
            found.document,
            found.segments.dropLast(1),
            target.role,
            target.start,
            end,
            keys,
            target.quoted,
            target.indent,
            target.flow,
        )
    }

    /** Whether the text from [from] on, past blanks, is the key's own colon (white space, a flow separator or the end). */
    private fun colonFollows(
        text: String,
        from: Int,
    ): Boolean {
        var k = from
        while (k < text.length && (text[k] == ' ' || text[k] == '\t')) k++
        return k < text.length && text[k] == ':' &&
            (k + 1 == text.length || text[k + 1].isWhitespace() || text[k + 1] in ",]}")
    }

    /**
     * Reads `text[from, to)` of one line: whether a comment (a `#` at the start or behind white space, outside quotes)
     * starts in it, where a quote that is still open at [to] was opened, and where the first `key:` separator is. A
     * quote opens only at the start, behind white space or behind `[`, `{`, `,` or `:`.
     */
    private fun scan(
        text: String,
        from: Int,
        to: Int,
    ): Scan {
        var separator = -1
        var j = from
        while (j < to) {
            val c = text[j]
            val atStart = j == from || isBlank(text[j - 1]) || text[j - 1] in "[{,:"
            when {
                c == '#' && (j == from || isBlank(text[j - 1])) -> {
                    return Scan(true, -1, separator)
                }

                (c == '"' || c == '\'') && atStart -> {
                    val close = closingQuote(text, j, to)
                    if (close < 0) return Scan(false, j, separator)
                    j = close + 1
                }

                c == ':' && separator < 0 && (j + 1 >= to || isBlank(text[j + 1])) -> {
                    separator = j
                    j++
                }

                else -> {
                    j++
                }
            }
        }
        return Scan(false, -1, separator)
    }

    /** The index of the quote that closes the one at [open], or -1 when [limit] comes first. */
    private fun closingQuote(
        text: String,
        open: Int,
        limit: Int,
    ): Int {
        val quote = text[open]
        var k = open + 1
        while (k < limit) {
            val c = text[k]
            when {
                quote == '"' && c == '\\' -> k += 2
                c != quote -> k++
                quote == '\'' && k + 1 < limit && text[k + 1] == '\'' -> k += 2
                else -> return k
            }
        }
        return -1
    }

    /**
     * What is open at [end] by SnakeYAML's events of `text[0, end)`: the innermost open collection, BLOCK for a block
     * collection or none. Only an error ends a collection early (a block collection closes at the end of the text), so
     * a flow collection is the one that stays open; a nesting beyond [YamlChecks.MAX_DEPTH] is refused later by
     * [KeyPaths].
     */
    private fun contextAt(
        text: String,
        end: Int,
    ): Context {
        val open = ArrayList<Context>()
        try {
            for (event in Yaml(YamlChecks.options()).parse(StringReader(text.substring(0, end)))) {
                when (event) {
                    is CollectionStartEvent -> {
                        open.add(
                            when {
                                !event.isFlow -> Context.BLOCK
                                event is MappingStartEvent -> Context.FLOW_MAPPING
                                else -> Context.FLOW_SEQUENCE
                            },
                        )
                    }

                    is CollectionEndEvent -> {
                        open.removeLastOrNull()
                    }

                    else -> {}
                }
            }
        } catch (_: YAMLException) {
            // the events before the error are what counts: the text ends inside the open collections
        } catch (_: NumberFormatException) {
            // SnakeYAML: an escape cut off at the end of the text or a \U above 7FFFFFFF, the same
        }
        return open.lastOrNull() ?: Context.BLOCK
    }

    /** The last character before [end] that is no white space and no comment, looking back over lines. */
    private fun lastSignificant(
        text: String,
        end: Int,
    ): Char {
        var lineEnd = end
        while (true) {
            val lineStart = lineStart(text, lineEnd)
            var stop = commentStart(text, lineStart, lineEnd)
            while (stop > lineStart && isBlank(text[stop - 1])) stop--
            if (stop > lineStart) return text[stop - 1]
            // a flow context has its `{` or `[` before the token, so the text start is never reached
            check(lineStart > 0) { "no bracket before the token" }
            lineEnd = lineStart - 1
        }
    }

    /** Where the comment of `text[from, to)` starts, or [to] when it has none. */
    private fun commentStart(
        text: String,
        from: Int,
        to: Int,
    ): Int {
        var j = from
        while (j < to) {
            val c = text[j]
            val atStart = j == from || isBlank(text[j - 1]) || text[j - 1] in "[{,:"
            when {
                c == '#' && (j == from || isBlank(text[j - 1])) -> return j
                (c == '"' || c == '\'') && atStart -> j = closingQuote(text, j, to).let { if (it < 0) to else it + 1 }
                else -> j++
            }
        }
        return to
    }

    /** The start of the run of plain characters that ends at [caret], not before [floor]. */
    private fun plainStart(
        text: String,
        caret: Int,
        floor: Int,
    ): Int {
        var s = caret
        while (s > floor && isPlain(text[s - 1])) s--
        return s
    }

    private fun lineStart(
        text: String,
        offset: Int,
    ): Int {
        var s = offset
        while (s > 0 && text[s - 1] != '\n' && text[s - 1] != '\r') s--
        return s
    }

    private fun isDocumentMarker(
        text: String,
        lineStart: Int,
    ) = (text.startsWith("---", lineStart) || text.startsWith("...", lineStart)) &&
        (lineStart + 3 >= text.length || text[lineStart + 3].isWhitespace())

    private fun isBlank(c: Char) = c == ' ' || c == '\t'

    private fun isPlain(c: Char) = !c.isWhitespace() && c !in ",[]{}:#\"'"
}
