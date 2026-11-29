package dev.sluide.jsonyaml

/**
 * The completion place in JSON: a tolerant forward scan of the text up to the caret that keeps the open containers in
 * a list (no recursion). The rules are exact and apply to any text, valid or not:
 * - Comments (`//`, `/* */`) are skipped in every dialect. A string ends at its closing quote or at a line break.
 *   A backslash skips the character behind it, except a line break: a lone backslash at a line end does not join the
 *   next line.
 * - A bracket opens a container wherever it stands; a closer pops only a container of its own kind at the top and is
 *   ignored otherwise. A comma in an object expects a key next, in an array a value; a colon after a key expects its
 *   value; any other token that does not fit its position is skipped without a change of state.
 * - The token at the caret is a string that the caret does not leave, or a word (a run without white space and
 *   without `,:{}[]"`) that ends at the caret. Where the scan expects a key it is a KEY place, where it expects a
 *   value a VALUE place, anywhere else there is none.
 * - The tail of a quoted token behind the caret runs to and including its closing quote, read as a string is read
 *   (a backslash skips the next character, also when the caret stands right behind the backslash); a quoted token
 *   that has no closing quote on its line, and a word, take the run of characters that are no delimiter (white space,
 *   `,:{}[]"`) and no backslash.
 * - Keys are unescaped as far as their escapes are complete: an incomplete `\u` or one with a character that is no
 *   ASCII hex digit stays as written, any other unknown escape loses its backslash (as in [JsonStrings.decode]).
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
        /** An open string that ends right behind a backslash, which skips the character at the limit. */
        val escaped: Boolean = false,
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

                text.startsWith("//", pos) -> {
                    val eol = lineEnd(text, pos)
                    if (eol >= caret) return null
                    pos = eol
                }

                text.startsWith("/*", pos) -> {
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
        val end = tailEnd(text, caret, open)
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

    /**
     * Where the token at [caret] ends: a quoted one at its closing quote on the line, else (or when the line has none)
     * after the run of tail characters.
     */
    private fun tailEnd(
        text: String,
        caret: Int,
        open: Token?,
    ): Int {
        if (open != null && open.quoted) {
            var i = caret
            if (open.escaped && i < text.length && !isLineBreak(text[i])) i++
            while (i < text.length) {
                val c = text[i]
                if (c == '"') return i + 1
                if (isLineBreak(c)) break
                i += if (c == '\\' && i + 1 < text.length && !isLineBreak(text[i + 1])) 2 else 1
            }
        }
        var end = caret
        while (end < text.length && isTail(text[end])) end++
        return end
    }

    private fun isLineBreak(c: Char) = c == '\n' || c == '\r'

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
        token.quoted && token.closed -> unescape(text, token.start, token.end)
        token.quoted -> text.substring(token.start + 1, token.end)
        else -> text.substring(token.start, token.end)
    }

    /** The value of the closed string token `text[start, end)`; an incomplete or bad `\u` escape stays as written. */
    private fun unescape(
        text: String,
        start: Int,
        end: Int,
    ): String {
        val out = StringBuilder()
        val last = end - 1
        var i = start + 1
        while (i < last) {
            val c = text[i]
            if (c != '\\' || i + 1 >= last) {
                out.append(c)
                i++
                continue
            }
            val escape = text[i + 1]
            if (escape == 'u') {
                val code = hexCode(text, i + 2, last)
                if (code < 0) out.append("\\u") else out.append(code.toChar())
                i += if (code < 0) 2 else 6
            } else {
                out.append(
                    when (escape) {
                        'b' -> '\b'
                        'f' -> '\u000c'
                        'n' -> '\n'
                        'r' -> '\r'
                        't' -> '\t'
                        else -> escape
                    },
                )
                i += 2
            }
        }
        return out.toString()
    }

    /** The value of the four hex digits at [from], or -1 when fewer than four before [limit] or one is no digit. */
    private fun hexCode(
        text: String,
        from: Int,
        limit: Int,
    ): Int {
        if (from + 4 > limit) return -1
        var code = 0
        for (k in from until from + 4) {
            val digit = hexDigit(text[k])
            if (digit < 0) return -1
            code = code * 16 + digit
        }
        return code
    }

    private fun hexDigit(c: Char) =
        when (c) {
            in '0'..'9' -> c - '0'
            in 'a'..'f' -> c - 'a' + 10
            in 'A'..'F' -> c - 'A' + 10
            else -> -1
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
            if (isLineBreak(c)) return Token(pos, i, true, false)
            if (c == '\\') {
                if (i + 1 >= limit) return Token(pos, limit, true, false, escaped = true)
                i += if (isLineBreak(text[i + 1])) 1 else 2
            } else {
                i++
            }
        }
        return Token(pos, limit, true, false)
    }

    private fun isDelimiter(c: Char) = c.isWhitespace() || c in ",:{}[]\""

    private fun isTail(c: Char) = !isDelimiter(c) && c != '\\'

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

                text.startsWith("//", pos) -> {
                    pos = lineEnd(text, pos)
                }

                text.startsWith("/*", pos) -> {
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
