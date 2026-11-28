package dev.sluide.jsonyaml

/**
 * Writes the tokens of [tokens] (a valid JSON text) with one item per line, iteratively: the open containers live in
 * a list. Comments keep their place by the rules of the Reformat feature (trailing, inline, own line); strings and
 * numbers are copied from [text]. Later lines are indented by [base] plus one [unit] per level.
 */
internal class JsonReformat(
    private val text: String,
    private val tokens: JsonTokenList,
    private val out: FormatBuilder,
    private val unit: String,
    private val base: String,
    private val lineBreak: String,
    private val cancelled: () -> Boolean,
) {
    /** Where the next token goes: normal, between a key and its colon, or between the colon and the value. */
    private enum class Slot { NORMAL, AFTER_KEY, AFTER_COLON }

    private class Frame(
        val isObject: Boolean,
    ) {
        var hasContent = false
        var shifted = false
    }

    private val frames = ArrayList<Frame>()
    private var depth = 0
    private var slot = Slot.NORMAL
    private var pendingSpace = false
    private var forceBreak = false
    private var lastWasOpen = true
    private var skipComma = -1

    /** Writes everything into the builder; false when [cancelled] said so. */
    fun write(): Boolean {
        var i = 0
        var count = 0
        while (i < tokens.size) {
            if (++count % CANCEL_INTERVAL == 0 && cancelled()) return false
            when (tokens.kind(i)) {
                JsonTokenKind.LINE_COMMENT, JsonTokenKind.BLOCK_COMMENT -> comment(i)
                JsonTokenKind.BEGIN_OBJECT, JsonTokenKind.BEGIN_ARRAY -> open(i)
                JsonTokenKind.END_OBJECT, JsonTokenKind.END_ARRAY -> close(i)
                JsonTokenKind.COMMA -> if (i != skipComma) comma()
                JsonTokenKind.COLON -> colon()
                JsonTokenKind.STRING -> if (keyExpected()) key(i) else scalar(i)
                else -> scalar(i)
            }
            i++
        }
        return true
    }

    private fun keyExpected() = slot == Slot.NORMAL && frames.isNotEmpty() && frames[frames.size - 1].isObject

    private fun indent() {
        out.append(base)
        out.appendRepeated(unit, depth)
    }

    private fun forcedLine() {
        out.append(lineBreak)
        indent()
    }

    /** A new line for an item or own-line comment; a blank one before it when the source had one. */
    private fun newLine(breaks: Int) {
        if (out.length == 0) return
        out.append(lineBreak)
        if (breaks >= 2 && !lastWasOpen) out.append(lineBreak)
        indent()
    }

    private fun startElement(breaks: Int) {
        if (pendingSpace) {
            out.append(' ')
            pendingSpace = false
        } else {
            newLine(breaks)
        }
    }

    private fun markContent() {
        if (frames.isNotEmpty()) frames[frames.size - 1].hasContent = true
    }

    private fun emit(i: Int) = out.append(text, tokens.start(i), tokens.end(i))

    /** Positions the writer before a value (a scalar or an opening bracket). */
    private fun place(i: Int) {
        markContent()
        if (slot == Slot.AFTER_COLON) {
            if (forceBreak) {
                forceBreak = false
                forcedLine()
            } else {
                out.append(' ')
            }
            pendingSpace = false
            slot = Slot.NORMAL
        } else {
            startElement(tokens.lineBreaks(i))
        }
    }

    private fun scalar(i: Int) {
        place(i)
        emit(i)
        finishValue(i)
    }

    private fun key(i: Int) {
        markContent()
        startElement(tokens.lineBreaks(i))
        emit(i)
        slot = Slot.AFTER_KEY
        lastWasOpen = false
    }

    private fun colon() {
        if (forceBreak) {
            forceBreak = false
            forcedLine()
        } else if (pendingSpace) {
            out.append(' ')
        }
        pendingSpace = false
        out.append(':')
        slot = Slot.AFTER_COLON
        lastWasOpen = false
    }

    private fun comma() {
        out.append(',')
        pendingSpace = false
        lastWasOpen = false
    }

    /** Opens a container; an empty one needs nothing special, [close] writes no line break before its closer. */
    private fun open(i: Int) {
        place(i)
        emit(i)
        frames.add(Frame(tokens.kind(i) == JsonTokenKind.BEGIN_OBJECT))
        depth++
        lastWasOpen = true
    }

    private fun close(i: Int) {
        val frame = frames.removeAt(frames.size - 1)
        depth--
        if (frame.hasContent) forcedLine()
        emit(i)
        finishValue(i)
    }

    /** A value ended at token [last]: the item is complete; a comma behind comments is written before them. */
    private fun finishValue(last: Int) {
        slot = Slot.NORMAL
        lastWasOpen = false
        pendingSpace = false
        if (frames.isEmpty()) return
        val frame = frames[frames.size - 1]
        if (frame.shifted) {
            frame.shifted = false
            depth--
        }
        var j = last + 1
        while (j < tokens.size && tokens.isComment(j)) j++
        if (j > last + 1 && j < tokens.size && tokens.kind(j) == JsonTokenKind.COMMA &&
            tokens.lead(last + 1) != JsonTokenList.BEFORE_COMMA
        ) {
            comma()
            skipComma = j
        }
    }

    private fun comment(i: Int) {
        markContent()
        if (slot != Slot.NORMAL) {
            oddComment(i)
            return
        }
        val lead = tokens.lead(i)
        val breaks = tokens.lineBreaks(i)
        val sameLine = breaks == 0 && out.length > 0
        when {
            pendingSpace -> out.append(' ')
            sameLine && lead != JsonTokenList.BEFORE_ITEM -> out.append(' ')
            else -> newLine(breaks)
        }
        emit(i)
        pendingSpace = lead != JsonTokenList.NOT_LEADING
        lastWasOpen = false
    }

    /** A comment between a key and its colon or between the colon and the value: inline, a line comment breaks. */
    private fun oddComment(i: Int) {
        if (forceBreak) {
            forceBreak = false
            forcedLine()
        } else {
            out.append(' ')
        }
        emit(i)
        if (tokens.kind(i) == JsonTokenKind.LINE_COMMENT) {
            forceBreak = true
            pendingSpace = false
            val frame = frames[frames.size - 1]
            if (!frame.shifted) {
                frame.shifted = true
                depth++
            }
        } else {
            pendingSpace = true
        }
    }

    private companion object {
        const val CANCEL_INTERVAL = 1024
    }
}
