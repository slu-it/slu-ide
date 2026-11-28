package dev.sluide.jsonyaml

/** A growable list of ints (event and token tables of a big file stay compact). */
internal class YamlInts(
    capacity: Int = 16,
) {
    var size = 0
        private set
    private var data = IntArray(capacity)

    fun add(value: Int) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = value
    }

    operator fun get(index: Int): Int = data[index]

    /** The index of the last element below [value] in this ascending list, or -1. */
    fun lastBelow(value: Int): Int {
        var low = 0
        var high = size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (data[mid] < value) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    /** The index of the first element at or above [value] in this ascending list, or [size]. */
    fun firstAtLeast(value: Int): Int = lastBelow(value) + 1
}

/**
 * The physical lines of a YAML text as the editor counts them (`\n`, `\r\n` and a lone `\r` each end one; a final
 * break does not start another line). Line 0 may start with a byte order mark, which is not part of its indentation.
 */
internal class YamlLines(
    private val text: String,
) {
    private val bom = JsonLines.bomLength(text)
    private val starts: IntArray
    val count: Int

    init {
        val list = YamlInts()
        list.add(0)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\n') {
                list.add(i + 1)
            } else if (c == '\r') {
                if (i + 1 < text.length && text[i + 1] == '\n') i++
                list.add(i + 1)
            }
            i++
        }
        var size = list.size
        if (size > 1 && list[size - 1] == text.length) size--
        count = size
        starts = IntArray(size) { list[it] }
    }

    fun start(line: Int): Int = starts[line]

    /** The start of the line after [line], or the end of the text. */
    fun next(line: Int): Int = if (line + 1 < count) starts[line + 1] else text.length

    /** The end of [line] without its line break. */
    fun end(line: Int): Int {
        val from = starts[line]
        var e = next(line)
        if (e > from && text[e - 1] == '\n') {
            e--
            if (e > from && text[e - 1] == '\r') e--
        } else if (e > from && text[e - 1] == '\r') {
            e--
        }
        return e
    }

    fun terminator(line: Int): String = text.substring(end(line), next(line))

    fun lineOf(offset: Int): Int {
        val found = starts.binarySearch(offset.coerceIn(0, text.length))
        return if (found >= 0) found else -found - 2
    }

    /** Where the indentation of [line] begins (after a byte order mark). */
    fun indentStart(line: Int): Int = if (line == 0) starts[0] + bom else starts[line]

    /** The number of leading spaces of [line]. */
    fun indent(line: Int): Int {
        val from = indentStart(line)
        var p = from
        val end = end(line)
        while (p < end && text[p] == ' ') p++
        return p - from
    }

    /** The offset of the first character of [line] that is not a space or a tab, or its end. */
    fun firstContent(line: Int): Int {
        var p = indentStart(line)
        val end = end(line)
        while (p < end && (text[p] == ' ' || text[p] == '\t')) p++
        return p
    }

    fun isBlank(line: Int): Boolean = firstContent(line) == end(line)

    /** The column of [offset] in its line (a byte order mark does not count). */
    fun column(offset: Int): Int = offset - indentStart(lineOf(offset))
}
