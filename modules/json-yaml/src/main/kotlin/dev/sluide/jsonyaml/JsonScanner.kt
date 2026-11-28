package dev.sluide.jsonyaml

internal enum class JsonTokenKind {
    BEGIN_OBJECT,
    END_OBJECT,
    BEGIN_ARRAY,
    END_ARRAY,
    COLON,
    COMMA,
    STRING,
    NUMBER,
    TRUE,
    FALSE,
    NULL,
    LINE_COMMENT,
    BLOCK_COMMENT,

    /** A character or word that starts no token. */
    UNKNOWN,

    /** A malformed token; [JsonScanner.message] says what, `start`/`end` is where. */
    ERROR,
    END,
}

/**
 * Reads the tokens of `text[from, limit)` one by one, each with its offsets. Whitespace is skipped, comments are
 * tokens. After [next], [kind], [start] and [end] describe the token (the problem for an ERROR); nothing is
 * allocated per token, and every character is read once.
 */
internal class JsonScanner(
    private val text: String,
    private val limit: Int,
    from: Int,
) {
    var kind = JsonTokenKind.END
        private set
    var start = from
        private set
    var end = from
        private set
    var message = ""
        private set

    private var pos = from

    fun next() {
        while (pos < limit && text[pos].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' }) pos++
        start = pos
        if (pos >= limit) return token(JsonTokenKind.END, pos)
        val c = text[pos]
        when {
            c == '{' -> token(JsonTokenKind.BEGIN_OBJECT, pos + 1)
            c == '}' -> token(JsonTokenKind.END_OBJECT, pos + 1)
            c == '[' -> token(JsonTokenKind.BEGIN_ARRAY, pos + 1)
            c == ']' -> token(JsonTokenKind.END_ARRAY, pos + 1)
            c == ':' -> token(JsonTokenKind.COLON, pos + 1)
            c == ',' -> token(JsonTokenKind.COMMA, pos + 1)
            c == '"' -> string()
            c == '-' || c in '0'..'9' -> number()
            c == '/' -> comment()
            c in 'a'..'z' || c in 'A'..'Z' -> word()
            else -> token(JsonTokenKind.UNKNOWN, pos + Character.charCount(text.codePointAt(pos)))
        }
    }

    private fun token(
        kind: JsonTokenKind,
        end: Int,
    ) {
        this.kind = kind
        this.end = end
        pos = end
    }

    private fun error(
        from: Int,
        to: Int,
        message: String,
    ) {
        this.message = message
        start = from
        token(JsonTokenKind.ERROR, to)
        pos = limit
    }

    private fun string() {
        var p = pos + 1
        while (true) {
            if (p >= limit) return error(start, limit, "The string is not closed.")
            val c = text[p]
            when {
                c == '"' -> {
                    return token(JsonTokenKind.STRING, p + 1)
                }

                c == '\\' -> {
                    if (p + 1 >= limit) return error(start, limit, "The string is not closed.")
                    val e = text[p + 1]
                    if (e in "\"\\/bfnrt") {
                        p += 2
                    } else if (e == 'u' && hex(p + 2, 4)) {
                        p += 6
                    } else {
                        val codePoint = text.codePointAt(p + 1)
                        val shown = show(codePoint)
                        return error(p, p + 1 + Character.charCount(codePoint), "Invalid escape \\$shown in a string.")
                    }
                }

                c < ' ' -> {
                    return error(p, p + 1, "Control character ${codePointLabel(c.code)} must be escaped in a string.")
                }

                else -> {
                    p++
                }
            }
        }
    }

    private fun hex(
        from: Int,
        count: Int,
    ): Boolean {
        if (from + count > limit) return false
        for (i in from until from + count) {
            if (text[i] !in '0'..'9' && text[i] !in 'a'..'f' && text[i] !in 'A'..'F') return false
        }
        return true
    }

    private fun number() {
        var p = pos
        while (p < limit &&
            text[p].let { it in '0'..'9' || it == '-' || it == '+' || it == '.' || it == 'e' || it == 'E' }
        ) {
            p++
        }
        if (validNumber(pos, p)) return token(JsonTokenKind.NUMBER, p)
        error(pos, p, "Invalid number ${cut(text.substring(pos, p))}.")
    }

    /** RFC 8259: `-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?` over exactly `[from, to)`. */
    private fun validNumber(
        from: Int,
        to: Int,
    ): Boolean {
        var i = from
        if (i < to && text[i] == '-') i++
        if (i < to && text[i] == '0') {
            i++
        } else if (i < to && text[i] in '1'..'9') {
            i = digits(i, to)
        } else {
            return false
        }
        if (i < to && text[i] == '.') {
            val after = digits(i + 1, to)
            if (after == i + 1) return false
            i = after
        }
        if (i < to && (text[i] == 'e' || text[i] == 'E')) {
            i++
            if (i < to && (text[i] == '+' || text[i] == '-')) i++
            val after = digits(i, to)
            if (after == i) return false
            i = after
        }
        return i == to
    }

    private fun digits(
        from: Int,
        to: Int,
    ): Int {
        var i = from
        while (i < to && text[i] in '0'..'9') i++
        return i
    }

    private fun comment() {
        if (pos + 1 < limit && text[pos + 1] == '/') {
            var p = pos + 2
            while (p < limit && text[p] != '\n' && text[p] != '\r') p++
            return token(JsonTokenKind.LINE_COMMENT, p)
        }
        if (pos + 1 < limit && text[pos + 1] == '*') {
            var p = pos + 2
            while (p + 1 < limit && !(text[p] == '*' && text[p + 1] == '/')) p++
            if (p + 1 >= limit) return error(start, limit, "The comment is not closed.")
            return token(JsonTokenKind.BLOCK_COMMENT, p + 2)
        }
        token(JsonTokenKind.UNKNOWN, pos + 1)
    }

    private fun word() {
        var p = pos
        while (p < limit && text[p].let { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' }) p++
        val kind =
            when {
                matches("true", p) -> JsonTokenKind.TRUE
                matches("false", p) -> JsonTokenKind.FALSE
                matches("null", p) -> JsonTokenKind.NULL
                else -> JsonTokenKind.UNKNOWN
            }
        token(kind, p)
    }

    private fun matches(
        word: String,
        end: Int,
    ) = end - pos == word.length && text.startsWith(word, pos)
}

internal fun codePointLabel(codePoint: Int) = "U+%04X".format(codePoint)

private val invisibleTypes =
    setOf(
        Character.CONTROL,
        Character.FORMAT,
        Character.SPACE_SEPARATOR,
        Character.LINE_SEPARATOR,
        Character.PARAGRAPH_SEPARATOR,
        Character.SURROGATE,
        Character.PRIVATE_USE,
        Character.UNASSIGNED,
    ).map { it.toInt() }.toSet()

/** A character for a message: itself, or its code point label when it is invisible (control, format, space...). */
internal fun show(codePoint: Int): String =
    if (Character.getType(codePoint) in
        invisibleTypes
    ) {
        codePointLabel(codePoint)
    } else {
        String(Character.toChars(codePoint))
    }

/** A decoded string for a message: cut to 60 characters, control characters as escapes so it stays on one line. */
internal fun quotedKey(key: String): String {
    val out = StringBuilder("\"")
    for (c in cut(key)) {
        when {
            c == '\n' -> out.append("\\n")
            c == '\r' -> out.append("\\r")
            c == '\t' -> out.append("\\t")
            c == '\b' -> out.append("\\b")
            c == '\u000c' -> out.append("\\f")
            c < ' ' || c == '\u007f' -> out.append("\\u%04x".format(c.code))
            else -> out.append(c)
        }
    }
    return out.append('"').toString()
}

/** [s] cut to 60 characters with an ellipsis. */
internal fun cut(s: String) = if (s.length > 60) s.take(60) + "…" else s
