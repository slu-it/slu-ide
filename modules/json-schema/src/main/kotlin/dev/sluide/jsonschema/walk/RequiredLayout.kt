package dev.sluide.jsonschema.walk

import dev.sluide.jsonschema.SchemaEdit
import dev.sluide.jsonyaml.JsonObject
import dev.sluide.jsonyaml.JsonScalar
import dev.sluide.jsonyaml.JsonValue

/**
 * Where and how the lines `key: value` of new members are written into an existing object, in its layout: the line
 * break of the text, the indentation of its members, JSON commas (also a trailing one) and comments at the end of the
 * object. Every function returns edits sorted by start that never overlap; none when the object cannot take a new line.
 */
internal object RequiredLayout {
    /** [entries] are the finished members (`"a": 1` or `a: 1`) to append to [obj], a JSON object. */
    fun json(
        text: String,
        obj: JsonObject,
        entries: List<String>,
    ): List<SchemaEdit> {
        val newline = newline(text)
        val open = obj.start
        val close = obj.end - 1
        val parentIndent = indentOf(text, open)
        val unit = if ('\t' in parentIndent) "\t" else "  "
        val first = obj.members.firstOrNull()
        val last = obj.members.lastOrNull()
        val memberIndent =
            if (last != null && blankBefore(text, last.keyStart)) {
                indentOf(text, last.keyStart)
            } else {
                parentIndent + unit
            }
        val braceOwnLine = blankBefore(text, close)
        val gapStart = last?.let { it.value.end } ?: (open + 1)
        val comma = findComma(text, gapStart, close)
        val trailing = comma != null
        val body =
            if (trailing) {
                entries.joinToString("") { "$newline$memberIndent$it," }
            } else {
                entries.joinToString(",") { "$newline$memberIndent$it" }
            }
        if (text.substring(open + 1, close).isBlank() && !braceOwnLine) {
            return listOf(SchemaEdit(open + 1, close, body + newline + parentIndent))
        }
        val base = if (comma != null) comma + 1 else gapStart
        val at = if (commentOnlyRest(text, base)) lineEnd(text, base) else base
        val edits = ArrayList<SchemaEdit>()
        // a first member on the brace line moves to a line of its own, like the new ones
        if (first != null && !blankBefore(text, first.keyStart) && text.substring(open + 1, first.keyStart).isBlank()) {
            edits += SchemaEdit(open + 1, first.keyStart, newline + memberIndent)
        }
        // so does every later member that follows its predecessor on the same line behind a bare comma
        for ((before, member) in obj.members.zipWithNext()) {
            val gap = text.substring(before.value.end, member.keyStart)
            if (!blankBefore(text, member.keyStart) && gap.trim() == ",") {
                edits += SchemaEdit(before.value.end, member.keyStart, "," + newline + memberIndent)
            }
        }
        if (last != null && !trailing) edits += SchemaEdit(gapStart, gapStart, ",")
        edits += SchemaEdit(at, at, body)
        if (!braceOwnLine) edits += SchemaEdit(close, close, newline + parentIndent)
        return merge(edits)
    }

    /**
     * [entries] are `key: value` members to append to [obj], a YAML mapping in flow style (`{a: 1}`): after the last
     * value, which is valid before a trailing comma too.
     */
    fun yamlFlow(
        obj: JsonObject,
        entries: List<String>,
    ): List<SchemaEdit> {
        val last =
            obj.members.lastOrNull()
                ?: return listOf(SchemaEdit(obj.start + 1, obj.end - 1, entries.joinToString(", ")))
        return listOf(SchemaEdit(last.value.end, last.value.end, entries.joinToString("") { ", $it" }))
    }

    /** [entries] are `key: value` members to append below the last member of [obj], a YAML block mapping. */
    fun yamlBlock(
        text: String,
        obj: JsonObject,
        entries: List<String>,
    ): List<SchemaEdit> {
        val newline = newline(text)
        val first = obj.members.first()
        // only `- ` markers may stand before the first key: `l: [a: 1]` is an implicit pair of a flow sequence
        if (!onlyDashesBefore(text, first.keyStart)) return emptyList()
        val indent = " ".repeat(first.keyStart - lineStart(text, first.keyStart))
        val value = obj.members.last().value
        val at = lineEnd(text, value.end)
        // A `|+` or `>+` scalar keeps the blank lines below it as its text: the new lines go below them.
        if (at < text.length && keepsBlankLines(text, value)) {
            val resume = skipBlankLines(text, at)
            return listOf(SchemaEdit(resume, resume, entries.joinToString("") { "$indent$it$newline" }))
        }
        return listOf(SchemaEdit(at, at, entries.joinToString("") { "$newline$indent$it" }))
    }

    private fun onlyDashesBefore(
        text: String,
        index: Int,
    ) = text.substring(lineStart(text, index), index).all { it == '-' || it == ' ' }

    private fun keepsBlankLines(
        text: String,
        value: JsonValue,
    ): Boolean {
        if (value !is JsonScalar ||
            !(text.startsWith("|", value.start) || text.startsWith(">", value.start))
        ) {
            return false
        }
        return '+' in text.substring(value.start, lineEnd(text, value.start))
    }

    private fun skipBlankLines(
        text: String,
        from: Int,
    ): Int {
        var at = from
        while (true) {
            val next = text.indexOf('\n', at)
            if (next < 0 || text.substring(at, next).isNotBlank()) return at
            at = next + 1
        }
    }

    private fun merge(edits: List<SchemaEdit>): List<SchemaEdit> {
        val merged = ArrayList<SchemaEdit>()
        for (edit in edits) {
            val previous = merged.lastOrNull()
            if (previous != null && previous.end == edit.start) {
                merged[merged.size - 1] = SchemaEdit(previous.start, edit.end, previous.text + edit.text)
            } else {
                merged += edit
            }
        }
        return merged
    }

    private fun newline(text: String): String {
        val at = text.indexOf('\n')
        return if (at > 0 && text[at - 1] == '\r') "\r\n" else "\n"
    }

    private fun lineStart(
        text: String,
        index: Int,
    ) = text.lastIndexOf('\n', index - 1) + 1

    private fun lineEnd(
        text: String,
        index: Int,
    ): Int {
        val at = text.indexOf('\n', index)
        return when {
            at < 0 -> text.length
            at > index && text[at - 1] == '\r' -> at - 1
            else -> at
        }
    }

    private fun indentOf(
        text: String,
        index: Int,
    ): String {
        val start = lineStart(text, index)
        return text.substring(start).takeWhile { it == ' ' || it == '\t' }
    }

    private fun blankBefore(
        text: String,
        index: Int,
    ) = text.substring(lineStart(text, index), index).isBlank()

    /** The first comma in `[from, to)` that is not inside a `//` or `/* */` comment, or null. */
    private fun findComma(
        text: String,
        from: Int,
        to: Int,
    ): Int? {
        var i = from
        while (i < to) {
            when {
                text.startsWith("//", i) -> {
                    i = lineEnd(text, i)
                }

                text.startsWith("/*", i) -> {
                    val end = text.indexOf("*/", i + 2)
                    i = if (end < 0) to else end + 2
                }

                text[i] == ',' -> {
                    return i
                }

                else -> {
                    i++
                }
            }
        }
        return null
    }

    /** Whether only blanks and comments that end on this line follow [from] up to the end of its line. */
    private fun commentOnlyRest(
        text: String,
        from: Int,
    ): Boolean {
        val end = lineEnd(text, from)
        var i = from
        while (i < end) {
            when {
                text[i] == ' ' || text[i] == '\t' -> {
                    i++
                }

                text.startsWith("//", i) -> {
                    return true
                }

                text.startsWith("/*", i) -> {
                    val close = text.indexOf("*/", i + 2)
                    if (close < 0 || close + 2 > end) return false
                    i = close + 2
                }

                else -> {
                    return false
                }
            }
        }
        return true
    }
}
