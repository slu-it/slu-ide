package dev.sluide.jsonyaml

/** What the parser meets, in text order, with the offsets of each piece; every method has an empty default. */
internal interface JsonHandler {
    fun comment(
        start: Int,
        end: Int,
    ) {}

    /** A comma right before the closing `}` or `]`. */
    fun trailingComma(
        start: Int,
        end: Int,
    ) {}

    fun beginObject(start: Int) {}

    fun endObject(end: Int) {}

    /** The string token of an object member's key, quotes included. */
    fun key(
        start: Int,
        end: Int,
    ) {}

    fun number(
        start: Int,
        end: Int,
    ) {}

    fun beginArray(start: Int) {}

    fun endArray(end: Int) {}

    /** A string, number, `true`, `false` or `null` as a value (an object key is [key]); numbers come after [number]. */
    fun value(
        start: Int,
        end: Int,
    ) {}
}

/** The first syntax error: where and what. */
internal class JsonSyntaxError(
    val start: Int,
    val end: Int,
    val message: String,
)

/**
 * Parses one JSON value (comments and trailing commas accepted, both reported to the [handler]) per [parse] call,
 * iteratively: the nesting lives in a list, not on the call stack. [cancelled] is asked every 1024 tokens across
 * all calls; once it says true, that call returns null at once and [stopped] stays true.
 */
internal class JsonParser(
    private val text: String,
    private val handler: JsonHandler,
    private val cancelled: () -> Boolean,
) {
    private enum class State {
        ROOT_VALUE,
        ROOT_DONE,
        OBJECT_KEY_OR_END,
        OBJECT_KEY,
        OBJECT_COLON,
        OBJECT_VALUE,
        OBJECT_AFTER_VALUE,
        ARRAY_VALUE_OR_END,
        ARRAY_VALUE,
        ARRAY_AFTER_VALUE,
    }

    private class Frame(
        val isObject: Boolean,
        val opened: Int,
    ) {
        var keyStart = 0
        var keyEnd = 0
    }

    private var tokens = 0

    /** True once [cancelled] has said so; the caller stops parsing then. */
    var stopped = false
        private set
    private var lineStarts: IntArray? = null

    /** Parses `text[from, to)`; the first error, or null when there is none (an empty range is fine). */
    fun parse(
        from: Int,
        to: Int,
    ): JsonSyntaxError? {
        val scanner = JsonScanner(text, to, from)
        val stack = ArrayList<Frame>()
        var state = State.ROOT_VALUE
        var commaStart = 0
        var commaEnd = 0
        while (true) {
            scanner.next()
            if (++tokens % CANCEL_INTERVAL == 0 && cancelled()) {
                stopped = true
                return null
            }
            val kind = scanner.kind
            if (kind == JsonTokenKind.LINE_COMMENT || kind == JsonTokenKind.BLOCK_COMMENT) {
                handler.comment(scanner.start, scanner.end)
                continue
            }
            val start = scanner.start
            val end = scanner.end
            if (kind == JsonTokenKind.ERROR) return JsonSyntaxError(start, end, scanner.message)
            val atEnd = kind == JsonTokenKind.END
            when (state) {
                State.ROOT_DONE -> {
                    return if (atEnd) {
                        null
                    } else {
                        JsonSyntaxError(
                            start,
                            end,
                            "Only one value is allowed; found more after the end.",
                        )
                    }
                }

                State.ROOT_VALUE, State.OBJECT_VALUE, State.ARRAY_VALUE, State.ARRAY_VALUE_OR_END -> {
                    when (kind) {
                        JsonTokenKind.BEGIN_OBJECT -> {
                            handler.beginObject(start)
                            stack.add(Frame(true, start))
                            state = State.OBJECT_KEY_OR_END
                        }

                        JsonTokenKind.BEGIN_ARRAY -> {
                            handler.beginArray(start)
                            stack.add(Frame(false, start))
                            state = State.ARRAY_VALUE_OR_END
                        }

                        JsonTokenKind.STRING, JsonTokenKind.TRUE, JsonTokenKind.FALSE, JsonTokenKind.NULL -> {
                            handler.value(start, end)
                            state = after(stack)
                        }

                        JsonTokenKind.NUMBER -> {
                            handler.number(start, end)
                            handler.value(start, end)
                            state = after(stack)
                        }

                        JsonTokenKind.END_ARRAY -> {
                            if (state == State.ARRAY_VALUE_OR_END || state == State.ARRAY_VALUE) {
                                if (state == State.ARRAY_VALUE) handler.trailingComma(commaStart, commaEnd)
                                stack.removeAt(stack.lastIndex)
                                handler.endArray(end)
                                state = after(stack)
                            } else {
                                return unexpectedValue(start, end)
                            }
                        }

                        JsonTokenKind.END -> {
                            return if (stack.isEmpty()) null else unclosed(stack.last(), end)
                        }

                        else -> {
                            return unexpectedValue(start, end)
                        }
                    }
                }

                State.OBJECT_KEY_OR_END, State.OBJECT_KEY -> {
                    when (kind) {
                        JsonTokenKind.STRING -> {
                            handler.key(start, end)
                            stack.last().keyStart = start
                            stack.last().keyEnd = end
                            state = State.OBJECT_COLON
                        }

                        JsonTokenKind.END_OBJECT -> {
                            if (state == State.OBJECT_KEY) handler.trailingComma(commaStart, commaEnd)
                            stack.removeAt(stack.lastIndex)
                            handler.endObject(end)
                            state = after(stack)
                        }

                        JsonTokenKind.END -> {
                            return unclosed(stack.last(), end)
                        }

                        else -> {
                            return JsonSyntaxError(
                                start,
                                end,
                                "Expected a key (a string in double quotes), found ${found(start, end)}.",
                            )
                        }
                    }
                }

                State.OBJECT_COLON -> {
                    when (kind) {
                        JsonTokenKind.COLON -> state = State.OBJECT_VALUE
                        JsonTokenKind.END -> return unclosed(stack.last(), end)
                        else -> return JsonSyntaxError(start, end, "Expected ':' after the key ${keyOf(stack.last())}.")
                    }
                }

                State.OBJECT_AFTER_VALUE -> {
                    when (kind) {
                        JsonTokenKind.COMMA -> {
                            commaStart = start
                            commaEnd = end
                            state = State.OBJECT_KEY
                        }

                        JsonTokenKind.END_OBJECT -> {
                            stack.removeAt(stack.lastIndex)
                            handler.endObject(end)
                            state = after(stack)
                        }

                        JsonTokenKind.END -> {
                            return unclosed(stack.last(), end)
                        }

                        else -> {
                            return JsonSyntaxError(
                                start,
                                end,
                                "Expected ',' or '}' after the value of ${keyOf(stack.last())}.",
                            )
                        }
                    }
                }

                State.ARRAY_AFTER_VALUE -> {
                    when (kind) {
                        JsonTokenKind.COMMA -> {
                            commaStart = start
                            commaEnd = end
                            state = State.ARRAY_VALUE
                        }

                        JsonTokenKind.END_ARRAY -> {
                            stack.removeAt(stack.lastIndex)
                            handler.endArray(end)
                            state = after(stack)
                        }

                        JsonTokenKind.END -> {
                            return unclosed(stack.last(), end)
                        }

                        else -> {
                            return JsonSyntaxError(start, end, "Expected ',' or ']' after the value.")
                        }
                    }
                }
            }
        }
    }

    private fun after(stack: List<Frame>) =
        when {
            stack.isEmpty() -> State.ROOT_DONE
            stack.last().isObject -> State.OBJECT_AFTER_VALUE
            else -> State.ARRAY_AFTER_VALUE
        }

    private fun unexpectedValue(
        start: Int,
        end: Int,
    ) = JsonSyntaxError(start, end, "Expected a value, found ${found(start, end)}.")

    private fun found(
        start: Int,
        end: Int,
    ): String {
        val codePoint = text.codePointAt(start)
        val shown =
            if (Character.charCount(codePoint) == end - start) show(codePoint) else cut(text.substring(start, end))
        return if (shown == "'") "\"'\"" else "'$shown'"
    }

    /** The decoded key of the member [frame] reads, in quotes. */
    private fun keyOf(frame: Frame) = quotedKey(JsonStrings.decode(text, frame.keyStart, frame.keyEnd))

    private fun unclosed(
        frame: Frame,
        at: Int,
    ): JsonSyntaxError {
        val kind = if (frame.isObject) "object" else "array"
        return JsonSyntaxError(at, at, "The $kind opened on line ${lineOf(frame.opened)} is not closed.")
    }

    /** The 1-based line of [offset] in the whole text; the line starts are indexed on the first call. */
    private fun lineOf(offset: Int): Int {
        val starts = lineStarts ?: indexLines().also { lineStarts = it }
        val index = starts.binarySearch(offset)
        return if (index >= 0) index + 1 else -index - 1
    }

    private fun indexLines(): IntArray {
        val starts = IntArray(1 + text.count { it == '\n' })
        var next = 1
        for (i in text.indices) if (text[i] == '\n') starts[next++] = i + 1
        return starts
    }

    private companion object {
        const val CANCEL_INTERVAL = 1024
    }
}

internal object JsonStrings {
    /** The value of the string token `text[start, end)` (quotes included), escapes resolved. */
    fun decode(
        text: String,
        start: Int,
        end: Int,
    ): String {
        val out = StringBuilder()
        var i = start + 1
        val last = end - 1
        while (i < last) {
            val c = text[i]
            if (c != '\\') {
                out.append(c)
                i++
                continue
            }
            when (val e = text[i + 1]) {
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

                'u' -> {
                    out.append(Integer.parseInt(text, i + 2, i + 6, 16).toChar())
                    i += 4
                }

                else -> {
                    out.append(e)
                }
            }
            i += 2
        }
        return out.toString()
    }
}
