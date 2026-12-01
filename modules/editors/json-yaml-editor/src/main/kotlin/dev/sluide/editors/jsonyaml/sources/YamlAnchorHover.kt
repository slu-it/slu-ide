package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.intelligence.HoverSource
import dev.sluide.editors.jsonyaml.schema.SCHEMA_TEXT_LIMIT
import dev.sluide.jsonyaml.YamlAnchor
import dev.sluide.jsonyaml.YamlAnchorIndex
import dev.sluide.jsonyaml.YamlAnchors
import java.nio.file.Path

private const val MAX_LINES = 20
private const val MAX_LINE_CHARS = 200
private const val MAX_BLOCK_CHARS = 4000

/** [text] cut to [max] characters, without half a surrogate pair; the caller adds the mark. */
private fun cut(
    text: String,
    max: Int,
): String {
    val end = if (Character.isHighSurrogate(text[max - 1])) max - 1 else max
    return text.substring(0, end)
}

/** The source text of the node [anchor] names, as written, from after `&name` and the white space behind it. */
internal fun anchorValue(
    text: String,
    anchor: YamlAnchor,
): String {
    var start = anchor.nameEnd
    while (start < text.length && text[start] in " \t\r\n") start++
    val end = minOf(anchor.nodeEnd, text.length)
    return if (start >= end) "" else text.substring(start, end).trimEnd()
}

private val LINE_BREAK = Regex("\r\n|\n|\r")

/** [lines] with the indentation all lines after the first share taken off (the first starts at the node). */
private fun dedented(lines: List<String>): List<String> {
    val rest = lines.drop(1)
    val common =
        rest.filter { it.isNotBlank() }.minOfOrNull { line -> line.takeWhile { it == ' ' || it == '\t' }.length } ?: 0
    return listOf(lines.first()) + rest.map { it.drop(common) }
}

/** The shortest run of backticks that [text] has no run of: a fence or code span of that length cannot be closed by it. */
private fun backticks(
    text: String,
    least: Int,
): String {
    val longest = Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0
    return "`".repeat(maxOf(least, longest + 1))
}

private fun lineOf(
    text: String,
    offset: Int,
): Int {
    var line = 1
    var i = 0
    while (i < offset) {
        val c = text[i]
        if (c == '\n' || (c == '\r' && text[i + 1] != '\n')) line++
        i++
    }
    return line
}

/** The Markdown of the alias at [offset]: its anchored node and where the anchor is; null on anything else. */
internal fun anchorHover(
    text: String,
    offset: Int,
    index: YamlAnchorIndex,
): String? {
    val alias = index.aliases[index.aliasAt(offset) ?: return null]
    val anchor = index.anchors[alias.anchor ?: return null]
    val lines = dedented(anchorValue(text, anchor).split(LINE_BREAK))
    val kept = lines.take(MAX_LINES).map { if (it.length > MAX_LINE_CHARS) cut(it, MAX_LINE_CHARS) + "…" else it }
    val joined = kept.joinToString("\n")
    val tooLong = joined.length > MAX_BLOCK_CHARS
    val shown = if (tooLong) cut(joined, MAX_BLOCK_CHARS) else joined
    val fence = backticks(shown, 3)
    val name = "&${anchor.name}"
    val span = backticks(name, 1)
    val padding = if (name.endsWith('`')) " " else ""
    val more =
        when {
            tooLong -> "\n… more"
            lines.size > MAX_LINES -> "\n… ${lines.size - MAX_LINES} more lines"
            else -> ""
        }
    val line = lineOf(text, anchor.nameStart)
    return "${fence}yaml\n$shown\n$fence$more\n\nAnchor $span$name$padding$span, line $line"
}

/** Whether [offset] is on a `*`, its name or right after it: the only places the index has an alias to show. */
private fun mayBeOnAlias(
    text: String,
    offset: Int,
): Boolean =
    text.length <= SCHEMA_TEXT_LIMIT &&
        offset in 0..text.length &&
        (YamlAnchors.startsAlias(text, offset) || (offset < text.length && text[offset] == '*'))

/** The hover of YAML editors: the anchor part of an alias first, then what [schema] says, below a rule. */
internal class YamlHover(
    private val schema: HoverSource,
    private val indexes: YamlAnchorIndexCache = YamlAnchorIndexCache(),
) : HoverSource {
    override fun hover(
        file: Path,
        text: String,
        offset: Int,
        cancelled: () -> Boolean,
    ): String? {
        val index = if (mayBeOnAlias(text, offset)) indexes.get(text, cancelled) else null
        val anchorPart = index?.let { anchorHover(text, offset, it) }
        val schemaPart = schema.hover(file, text, offset, cancelled)
        return when {
            anchorPart == null -> schemaPart
            schemaPart == null -> anchorPart
            else -> "$anchorPart\n\n---\n\n$schemaPart"
        }
    }
}
