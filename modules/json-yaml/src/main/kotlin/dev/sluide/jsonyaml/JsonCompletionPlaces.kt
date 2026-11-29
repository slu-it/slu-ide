package dev.sluide.jsonyaml

/**
 * The completion place in JSON: a tolerant forward scan of the text up to the caret that keeps the open containers in
 * a list (no recursion). The rules are exact and apply to any text, valid or not:
 * - Comments (`//`, `/* */`) are skipped in every dialect. A string ends at its closing quote or at a line break.
 * - A bracket opens a container wherever it stands; a closer pops only a container of its own kind at the top and is
 *   ignored otherwise. A comma in an object expects a key next, in an array a value; a colon after a key expects its
 *   value; any other token that does not fit its position is skipped without a change of state.
 * - The token at the caret is a string that the caret does not leave, or a word (a run without white space and
 *   without `,:{}[]"`) that ends at the caret. Where the scan expects a key it is a KEY place, where it expects a
 *   value a VALUE place, anywhere else there is none.
 * - The token's tail behind the caret is the run of letters, digits and `_-.$` and, for a quoted token, the closing
 *   quote right behind it.
 * - The keys behind the caret are the strings and words followed by `:` at the object's own level, up to its closing
 *   bracket (any closer at that level ends the scan).
 */
internal object JsonCompletionPlaces {
    private enum class State { EXPECT_KEY, AFTER_KEY, EXPECT_VALUE, AFTER_VALUE }

    private class Frame(
        val isObject: Boolean,
        val segment: PathSegment,
    ) {
        var state = if (isObject) State.EXPECT_KEY else State.EXPECT_VALUE
        var key = ""
        var items = 0
        val keys = ArrayList<String>()
    }

    private class Token(
        val start: Int,
        val end: Int,
        val quoted: Boolean,
        val closed: Boolean,
    )

    fun at(
        text: String,
        caret: Int,
        dialect: JsonDialect?,
    ): CompletionPlace? {
        val from = JsonLines.bomLength(text)
        if (dialect == JsonDialect.LINES || caret < from || caret > text.length) return null
        val stack = ArrayList<Frame>()
        var rootDone = false
        var pos = from
        var open: Token? = null
        while (pos < caret) {
            val c = text[pos]
            when {
                c.isWhitespace() -> {
                    pos++
                }

                c == '/' && text.startsWith("//", pos) -> {
                    val eol = lineEnd(text, pos)
                    if (eol >= caret) return null
                    pos = eol
                }

                c == '/' && text.startsWith("/*", pos) -> {
                    val close = text.indexOf("*/", pos + 2)
                    if (close < 0 || close + 2 > caret) return null
                    pos = close + 2
                }

                c == ',' -> {
                    stack.lastOrNull()?.let { it.state = if (it.isObject) State.EXPECT_KEY else State.EXPECT_VALUE }
                    pos++
                }

                c == ':' -> {
                    stack.lastOrNull()?.let { if (it.state == State.AFTER_KEY) it.state = State.EXPECT_VALUE }
                    pos++
                }

                c == '{' || c == '[' -> {
                    stack.add(Frame(c == '{', segmentOfNext(stack)))
                    pos++
                }

                c == '}' || c == ']' -> {
                    if (stack.lastOrNull()?.isObject == (c == '}')) {
                        stack.removeAt(stack.lastIndex)
                        if (stack.isEmpty()) rootDone = true else valueDone(stack.last())
                    }
                    pos++
                }

                else -> {
                    val token = token(text, pos, caret)
                    if (token.end == caret && !(token.quoted && token.closed)) {
                        open = token
                        pos = caret
                    } else {
                        val frame = stack.lastOrNull()
                        when {
                            frame == null -> rootDone = true
                            frame.state == State.EXPECT_KEY -> keyDone(text, frame, token)
                            frame.state == State.EXPECT_VALUE -> valueDone(frame)
                        }
                        pos = token.end
                    }
                }
            }
        }
        return place(text, caret, stack, rootDone, open)
    }

    private fun place(
        text: String,
        caret: Int,
        stack: List<Frame>,
        rootDone: Boolean,
        open: Token?,
    ): CompletionPlace? {
        val top = stack.lastOrNull()
        val role =
            when {
                top == null -> if (rootDone) return null else CompletionPlace.Role.VALUE
                top.state == State.EXPECT_KEY -> CompletionPlace.Role.KEY
                top.state == State.EXPECT_VALUE -> CompletionPlace.Role.VALUE
                else -> return null
            }
        val start = open?.start ?: caret
        val quoted = open?.quoted ?: false
        var end = caret
        while (end < text.length && isIdentifier(text[end])) end++
        if (quoted && end < text.length && text[end] == '"') end++
        val path = ArrayList<PathSegment>()
        for (i in 1 until stack.size) path.add(stack[i].segment)
        if (role == CompletionPlace.Role.VALUE && top != null) path.add(segmentOfNext(stack))
        val keys =
            if (role == CompletionPlace.Role.KEY &&
                top != null
            ) {
                top.keys.toSet() + keysBehind(text, end)
            } else {
                emptySet()
            }
        return CompletionPlace(0, path, role, start, end, keys, quoted, indentOf(text, caret))
    }

    private fun segmentOfNext(stack: List<Frame>): PathSegment {
        val parent = stack.lastOrNull() ?: return PathSegment.Key("")
        return if (parent.isObject) PathSegment.Key(parent.key) else PathSegment.Index(parent.items)
    }

    private fun valueDone(frame: Frame) {
        if (!frame.isObject) frame.items++
        frame.state = State.AFTER_VALUE
    }

    private fun keyDone(
        text: String,
        frame: Frame,
        token: Token,
    ) {
        frame.key = keyOf(text, token)
        frame.keys.add(frame.key)
        frame.state = State.AFTER_KEY
    }

    /** The unescaped text of a closed string, the text of an unclosed one or of a word. */
    private fun keyOf(
        text: String,
        token: Token,
    ) = when {
        token.quoted && token.closed -> JsonStrings.decode(text, token.start, token.end)
        token.quoted -> text.substring(token.start + 1, token.end)
        else -> text.substring(token.start, token.end)
    }

    /** The string or word starting at [pos], read up to [limit] at most. */
    private fun token(
        text: String,
        pos: Int,
        limit: Int,
    ): Token {
        var i = pos
        if (text[pos] != '"') {
            while (i < limit && !isDelimiter(text[i])) i++
            return Token(pos, i, false, true)
        }
        i++
        while (i < limit) {
            val c = text[i]
            if (c == '"') return Token(pos, i + 1, true, true)
            if (c == '\n' || c == '\r') return Token(pos, i, true, false)
            i += if (c == '\\') 2 else 1
        }
        return Token(pos, limit, true, false)
    }

    private fun isDelimiter(c: Char) = c.isWhitespace() || c in ",:{}[]\""

    private fun isIdentifier(c: Char) = c.isLetterOrDigit() || c in "_-.$"

    private fun lineEnd(
        text: String,
        from: Int,
    ): Int {
        var i = from
        while (i < text.length && text[i] != '\n' && text[i] != '\r') i++
        return i
    }

    private fun indentOf(
        text: String,
        caret: Int,
    ): String {
        var lineStart = caret
        while (lineStart > 0 && text[lineStart - 1] != '\n' && text[lineStart - 1] != '\r') lineStart--
        var end = lineStart
        while (end < caret && (text[end] == ' ' || text[end] == '\t')) end++
        return text.substring(lineStart, end)
    }

    /** The keys of the object at its own level from [from] to its closing bracket. */
    private fun keysBehind(
        text: String,
        from: Int,
    ): Set<String> {
        val keys = HashSet<String>()
        var depth = 0
        var candidate: String? = null
        var pos = from
        while (pos < text.length) {
            val c = text[pos]
            when {
                c.isWhitespace() -> {
                    pos++
                }

                c == '/' && text.startsWith("//", pos) -> {
                    pos = lineEnd(text, pos)
                }

                c == '/' && text.startsWith("/*", pos) -> {
                    val close = text.indexOf("*/", pos + 2)
                    if (close < 0) return keys
                    pos = close + 2
                }

                c == '{' || c == '[' -> {
                    depth++
                    candidate = null
                    pos++
                }

                c == '}' || c == ']' -> {
                    if (depth == 0) return keys
                    depth--
                    candidate = null
                    pos++
                }

                c == ',' -> {
                    candidate = null
                    pos++
                }

                c == ':' -> {
                    candidate?.let(keys::add)
                    candidate = null
                    pos++
                }

                else -> {
                    val token = token(text, pos, text.length)
                    candidate = if (depth == 0) keyOf(text, token) else null
                    pos = token.end
                }
            }
        }
        return keys
    }
}
