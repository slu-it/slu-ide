package dev.sluide.jsonyaml

import org.yaml.snakeyaml.error.Mark

/**
 * The YAML source text as SnakeYAML's marks point into it: marks count code points, so [offset] turns them into char
 * (UTF-16) offsets; lines are counted as the editor does (`\n`, `\r\n` and a lone `\r` each end one).
 */
internal class YamlOffsets(
    private val text: String,
) {
    private val lineStarts: IntArray =
        buildList {
            add(0)
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\n' || (c == '\r' && text.getOrNull(i + 1) != '\n')) add(i + 1)
                i++
            }
        }.toIntArray()

    /** Without surrogate pairs, code point indices are char offsets. */
    private val simple = text.none { it.isSurrogate() }

    // The last conversion: marks mostly come in source order, so the next one starts from here.
    private var lastIndex = 0
    private var lastOffset = 0

    /** The char offset of the code point index [index] (as in a [Mark]), clamped to the text. */
    fun ofCodePoint(index: Int): Int {
        if (simple) return index.coerceIn(0, text.length)
        val offset =
            try {
                text.offsetByCodePoints(lastOffset, index - lastIndex)
            } catch (_: IndexOutOfBoundsException) {
                return if (index <= 0) 0 else text.length
            }
        lastIndex = index
        lastOffset = offset
        return offset
    }

    fun offset(mark: Mark): Int = ofCodePoint(mark.index)

    /** The 0-based line of the char [offset]. */
    fun line(offset: Int): Int {
        val found = lineStarts.binarySearch(offset)
        return if (found >= 0) found else -found - 2
    }
}
