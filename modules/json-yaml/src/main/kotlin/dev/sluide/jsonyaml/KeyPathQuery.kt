package dev.sluide.jsonyaml

/**
 * One step of a query: the key [name], or the array [index] when [name] is null. A JSON Pointer token
 * ([pointerToken]) is a name that also matches the array item with that number. [label] is the step as written.
 */
internal class QuerySegment(
    val label: String,
    val name: String?,
    val index: Int,
    val pointerToken: Boolean = false,
)

internal sealed interface ParsedQuery {
    class Path(
        val segments: List<QuerySegment>,
    ) : ParsedQuery

    class Failure(
        val message: String,
    ) : ParsedQuery
}

/**
 * Reads a path typed by the user. The first character picks the notation: `/` JSON Pointer, `$` JSONPath, `.` jq,
 * anything else dotted (`a.b[1]`, `[a.b]` for a key with dots). Only names and indexes are understood.
 */
internal object KeyPathQuery {
    private const val UNSUPPORTED = "Only names and indexes are supported."

    private class QueryError(
        val reason: String,
    ) : RuntimeException(reason, null, false, false)

    private fun unsupported(): Nothing = throw QueryError(UNSUPPORTED)

    private fun malformed(reason: String): Nothing = throw QueryError("Not a path: $reason")

    fun parse(query: String): ParsedQuery {
        val lines = query.trim { it == '\r' || it == '\n' }
        // jq lets a path end in spaces; in the other notations a space belongs to the last key
        val text = if (lines.startsWith('.')) lines.trimEnd(' ') else lines
        return try {
            ParsedQuery.Path(
                when {
                    text.isEmpty() || text == "." -> emptyList()
                    text[0] == '/' -> pointer(text)
                    text[0] == '$' -> jsonPath(Cursor(text, 1))
                    text[0] == '.' -> jq(Cursor(text, 0))
                    else -> dotted(Cursor(text, 0))
                },
            )
        } catch (e: QueryError) {
            ParsedQuery.Failure(e.reason)
        }
    }

    private class Cursor(
        val text: String,
        var pos: Int,
    ) {
        val atEnd get() = pos >= text.length

        fun peek(offset: Int = 0) = text.getOrNull(pos + offset)

        fun skipSpaces() {
            while (!atEnd && text[pos] == ' ') pos++
        }
    }

    private fun pointer(text: String): List<QuerySegment> =
        text.substring(1).split('/').map { raw -> QuerySegment("/$raw", unescapePointer(raw), -1, pointerToken = true) }

    private fun unescapePointer(raw: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i++]
            if (c != '~') {
                out.append(c)
                continue
            }
            when (raw.getOrNull(i++)) {
                '0' -> out.append('~')
                '1' -> out.append('/')
                else -> malformed("'~' must be followed by 0 or 1")
            }
        }
        return out.toString()
    }

    private fun jsonPath(cursor: Cursor): List<QuerySegment> {
        val segments = ArrayList<QuerySegment>()
        while (!cursor.atEnd) {
            val start = cursor.pos
            when (cursor.text[start]) {
                '.' -> {
                    if (cursor.peek(1) == '.' || cursor.peek(1) == '*') unsupported()
                    cursor.pos++
                    val name = readWhile(cursor) { it == '_' || it.isLetterOrDigit() || it.code >= 0x80 }
                    if (name.isEmpty()) malformed("a name must follow '.'")
                    segments.add(QuerySegment(cursor.text.substring(start, cursor.pos), name, -1))
                    expectBoundary(cursor)
                }

                '[' -> {
                    segments.add(bracket(cursor, singleQuotes = true))
                }

                else -> {
                    malformed("expected '.' or '[' at '${cursor.text[start]}'")
                }
            }
        }
        return segments
    }

    private fun jq(cursor: Cursor): List<QuerySegment> {
        val segments = ArrayList<QuerySegment>()
        while (!cursor.atEnd) {
            val start = cursor.pos
            if (cursor.text[start] == '[') {
                segments.add(bracket(cursor, singleQuotes = false))
                continue
            }
            if (cursor.text[start] != '.') {
                if (isFilterSyntax(cursor.text[start])) unsupported()
                malformed("expected '.' or '[' at '${cursor.text[start]}'")
            }
            when (cursor.peek(1)) {
                // `.*` needs no case: the filter characters after a dot are unsupported below
                '.' -> {
                    unsupported()
                }

                '[' -> {
                    cursor.pos++
                }

                '"' -> {
                    cursor.pos++
                    val name = readQuoted(cursor, '"')
                    segments.add(QuerySegment(cursor.text.substring(start, cursor.pos), name, -1))
                }

                else -> {
                    cursor.pos++
                    val match =
                        SHORTHAND_NAME.matchAt(cursor.text, cursor.pos) ?: run {
                            if (isFilterSyntax(cursor.peek())) unsupported()
                            malformed("a name must follow '.'")
                        }
                    val name = match.value
                    cursor.pos += name.length
                    segments.add(QuerySegment(cursor.text.substring(start, cursor.pos), name, -1))
                    expectBoundary(cursor, jq = true)
                }
            }
        }
        return segments
    }

    private fun dotted(cursor: Cursor): List<QuerySegment> {
        val segments = ArrayList<QuerySegment>()
        while (!cursor.atEnd) {
            val start = cursor.pos
            if (cursor.text[start] == '[') {
                segments.add(dottedBracket(cursor))
                continue
            }
            if (start > 0) cursor.pos++
            val name = readWhile(cursor) { it != '.' && it != '[' }
            if (name.isEmpty()) malformed("a name must follow '.'")
            if (']' in name) malformed("unexpected ']'")
            segments.add(QuerySegment(cursor.text.substring(start, cursor.pos), name, -1))
        }
        return segments
    }

    /** `[1]` is an index, `[a.b]` a key; the `]` closing it is the first one followed by the end, `.` or `[`. */
    private fun dottedBracket(cursor: Cursor): QuerySegment {
        val text = cursor.text
        var close = cursor.pos + 1
        while (close < text.length && !closesBracket(text, close)) close++
        if (close >= text.length) malformed("'[' is not closed")
        val content = text.substring(cursor.pos + 1, close)
        val label = text.substring(cursor.pos, close + 1)
        cursor.pos = close + 1
        if (!DIGITS.matches(content)) return QuerySegment(label, content, -1)
        return QuerySegment(label, null, number(content))
    }

    private fun closesBracket(
        text: String,
        at: Int,
    ): Boolean = text[at] == ']' && text.getOrNull(at + 1).let { it == null || it == '.' || it == '[' }

    /** `[0]`, `["name"]` (and `['name']` in JSONPath) from the `[` on. */
    private fun bracket(
        cursor: Cursor,
        singleQuotes: Boolean,
    ): QuerySegment {
        val start = cursor.pos
        cursor.pos++
        cursor.skipSpaces()
        val c = cursor.peek() ?: malformed("'[' is not closed")
        var name: String? = null
        var index = -1
        when {
            c == '"' || (singleQuotes && c == '\'') -> name = readQuoted(cursor, c)
            c in '0'..'9' -> index = number(readWhile(cursor) { it in '0'..'9' })
            c == '*' || c == '?' || c == '-' || c == ']' || c == ':' -> unsupported()
            else -> malformed("expected an index or a quoted name after '['")
        }
        cursor.skipSpaces()
        when (cursor.peek()) {
            ']' -> cursor.pos++
            ',', ':' -> unsupported()
            null -> malformed("'[' is not closed")
            else -> malformed("expected ']' at '${cursor.peek()}'")
        }
        return QuerySegment(cursor.text.substring(start, cursor.pos), name, index)
    }

    private fun number(digits: String): Int = digits.toIntOrNull() ?: malformed("the index $digits is too large")

    /** After a name only `.` or `[` or the end may follow. */
    private fun expectBoundary(
        cursor: Cursor,
        jq: Boolean = false,
    ) {
        val c = cursor.peek() ?: return
        if (c == '.' || c == '[') return
        if (jq && isFilterSyntax(c)) unsupported()
        malformed("unexpected '$c'")
    }

    /** What jq reads as a filter, not as a path: pipes, commas, operators, a space. */
    private fun isFilterSyntax(c: Char?) = c != null && c in " |,?()+-*/%=<>!&{}"

    private inline fun readWhile(
        cursor: Cursor,
        accept: (Char) -> Boolean,
    ): String {
        val from = cursor.pos
        while (!cursor.atEnd && accept(cursor.text[cursor.pos])) cursor.pos++
        return cursor.text.substring(from, cursor.pos)
    }

    /** The string literal in [quote]s at the cursor, escapes resolved; the cursor ends behind the closing quote. */
    private fun readQuoted(
        cursor: Cursor,
        quote: Char,
    ): String {
        val text = cursor.text
        val out = StringBuilder()
        var i = cursor.pos + 1
        while (i < text.length) {
            val c = text[i++]
            when {
                c == quote -> {
                    cursor.pos = i
                    return out.toString()
                }

                c != '\\' -> {
                    out.append(c)
                }

                else -> {
                    val e = text.getOrNull(i++) ?: malformed("the string ends after a backslash")
                    when (e) {
                        'b' -> {
                            out.append('\b')
                        }

                        'f' -> {
                            out.append('\u000c')
                        }

                        'n' -> {
                            out.append('\n')
                        }

                        'r' -> {
                            out.append('\r')
                        }

                        't' -> {
                            out.append('\t')
                        }

                        '\\', '/', '"', '\'' -> {
                            out.append(e)
                        }

                        'u' -> {
                            val digits = HEX4.matchAt(text, i) ?: malformed("\\u needs four hex digits")
                            out.append(digits.value.toInt(16).toChar())
                            i += digits.value.length
                        }

                        else -> {
                            malformed("unknown escape \\$e")
                        }
                    }
                }
            }
        }
        malformed("the string is not closed")
    }
}

private val DIGITS = Regex("[0-9]+")
private val HEX4 = Regex("[0-9a-fA-F]{4}")
