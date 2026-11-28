package dev.sluide.jsonyaml

import org.yaml.snakeyaml.DumperOptions.ScalarStyle
import org.yaml.snakeyaml.events.AliasEvent
import org.yaml.snakeyaml.events.CollectionEndEvent
import org.yaml.snakeyaml.events.CollectionStartEvent
import org.yaml.snakeyaml.events.DocumentStartEvent
import org.yaml.snakeyaml.events.Event
import org.yaml.snakeyaml.events.MappingStartEvent
import org.yaml.snakeyaml.events.ScalarEvent
import org.yaml.snakeyaml.events.SequenceStartEvent

/**
 * Fills a [NodeTable] from SnakeYAML's events, one document after the other; feeds one event at a time.
 *
 * A node starts where its text starts: a member at its key, an item of a block sequence at its `-`, any other value
 * where it begins, which includes an anchor or tag before it (SnakeYAML's event marks start there). A block
 * collection ends at the end of its last child, so the blank lines and comments behind it are not in it; a flow
 * collection ends after its closing bracket. A complex key
 * (a collection) and an alias key name their member `?` and `*name`, and the collection's own events are skipped.
 */
internal class YamlKeyPathBuilder(
    private val text: String,
    private val offsets: YamlOffsets,
) {
    private val table = NodeTable()
    private val docs = Documents()

    /** The key segment of each member node by node number, null for roots and items. */
    private val keys = ArrayList<PathSegment.Key?>()

    // One entry per open collection.
    private var open = IntArray(16)
    private var items = IntArray(16)
    private var keyStart = IntArray(16)
    private var keyEnd = IntArray(16)
    private var keyName = arrayOfNulls<PathSegment.Key>(16)
    private var bracketed = BooleanArray(16)

    /** The column of the `-` of each open block sequence. */
    private var dashColumn = IntArray(16)
    private var mapping = BooleanArray(16)
    private var expectKey = BooleanArray(16)
    private var depth = 0

    /** Collections nested in a complex key that are being skipped. */
    private var skipped = 0

    private val complexKey = PathSegment.Key("?", false)

    /** The key segments by name, so that a key repeated in a thousand mappings is one object. */
    private val sharedKeys = HashMap<String, PathSegment.Key>()

    /** Where the last node ended, which is where a block collection ends. */
    private var lastEnd = 0

    fun index(): KeyPathIndex {
        val named = keys // the lambda keeps this list, not the builder with its line table
        return KeyPathIndex(table, docs) { node -> named[node] as PathSegment.Key }
    }

    /** False when the walk must stop (the depth limit; the open collections end there). */
    fun accept(event: Event): Boolean {
        when (event) {
            is DocumentStartEvent -> {
                depth = 0
                skipped = 0
                docs.add(offsets.offset(event.startMark), docs.size)
            }

            is ScalarEvent -> {
                scalar(event)
            }

            is AliasEvent -> {
                alias(event)
            }

            is CollectionStartEvent -> {
                return collectionStart(event)
            }

            is CollectionEndEvent -> {
                collectionEnd(event)
            }

            else -> {}
        }
        return true
    }

    /** Ends every open collection at [offset] (a syntax error or the depth limit). */
    fun truncate(offset: Int) {
        while (depth > 0) table.close(open[--depth], offset)
    }

    private fun scalar(event: ScalarEvent) {
        if (skipped > 0) return
        val start = offsets.offset(event.startMark)
        var end = offsets.offset(event.endMark)
        if (event.scalarStyle == ScalarStyle.LITERAL || event.scalarStyle == ScalarStyle.FOLDED) {
            // the end mark is after the trailing line breaks; the start (`|`, `>`, anchor or tag) is not white space
            while (text[end - 1].isWhitespace()) end--
        }
        if (expectsKey()) {
            takeKey(sharedKey(event.value), start, end)
            return
        }
        if (depth == 0 && start == end) return // an empty document has no root
        leaf(start, end)
    }

    private fun sharedKey(name: String) = sharedKeys.getOrPut(name) { PathSegment.Key(name) }

    private fun alias(event: AliasEvent) {
        if (skipped > 0) return
        val start = offsets.offset(event.startMark)
        val end = offsets.offset(event.endMark)
        if (expectsKey()) {
            takeKey(PathSegment.Key("*${event.anchor}", false), start, end)
            return
        }
        leaf(start, end)
    }

    private fun leaf(
        start: Int,
        end: Int,
    ) {
        table.close(add(start), end)
        lastEnd = end
    }

    private fun collectionStart(event: CollectionStartEvent): Boolean {
        val start = offsets.offset(event.startMark)
        if (depth + skipped >= YamlChecks.MAX_DEPTH) {
            truncate(start)
            return false
        }
        if (skipped > 0 || expectsKey()) {
            if (skipped == 0) takeKey(complexKey, start, start)
            skipped++
            return true
        }
        val node = add(start)
        if (depth == open.size) grow()
        open[depth] = node
        items[depth] = 0
        bracketed[depth] = event.isFlow && (event !is MappingStartEvent || opensWithBrace(event))
        mapping[depth] = event is MappingStartEvent
        if (event is SequenceStartEvent && !event.isFlow) {
            // a block sequence's start event ends at its first dash, also behind an anchor or tag
            val dash = offsets.offset(event.endMark)
            dashColumn[depth] = dash - lineStart(dash)
        }
        expectKey[depth] = true
        depth++
        return true
    }

    private fun collectionEnd(event: CollectionEndEvent) {
        if (skipped > 0) {
            skipped--
            return
        }
        depth--
        val end = if (bracketed[depth]) offsets.offset(event.endMark) else lastEnd
        table.close(open[depth], end)
        lastEnd = end
    }

    /**
     * Whether a flow mapping starts with `{` (its start event ends right after it, behind an anchor or tag too). A
     * one-pair mapping in a flow sequence (`[a: 1]`) has no braces, and its end event is placed at the next token.
     */
    private fun opensWithBrace(event: MappingStartEvent) = text[offsets.offset(event.endMark) - 1] == '{'

    /** Whether the event at the current position is a mapping's key. */
    private fun expectsKey(): Boolean = depth > 0 && mapping[depth - 1] && expectKey[depth - 1]

    private fun takeKey(
        key: PathSegment.Key,
        start: Int,
        end: Int,
    ) {
        val top = depth - 1
        expectKey[top] = false
        keyName[top] = key
        keyStart[top] = start
        keyEnd[top] = end
    }

    /** Adds the node of a value starting at [start]: a root, a member (after its key) or an item. */
    private fun add(start: Int): Int {
        val top = depth - 1
        if (top < 0) {
            val root = table.add(start, -1, -1, -1)
            keys.add(null)
            docs.setRoot(docs.size - 1, root)
            return root
        }
        if (!mapping[top]) {
            keys.add(null)
            val itemStart = if (bracketed[top]) start else dashOf(start, dashColumn[top])
            return table.add(itemStart, open[top], -1, items[top]++)
        }
        expectKey[top] = true
        keys.add(keyName[top])
        return table.add(keyStart[top], open[top], keyEnd[top], -1)
    }

    /**
     * The `-` of the block sequence item whose value starts at [valueStart]: on the nearest line at or above the value
     * whose character at [column] is a `-` with only spaces or a parent's `- ` in front of it. A comment line never
     * has one. The value start when there is none.
     */
    private fun dashOf(
        valueStart: Int,
        column: Int,
    ): Int {
        var from = lineStart(valueStart)
        while (true) {
            if (isDashAt(from, column)) return from + column
            if (from == 0) return valueStart
            // the `\n` of a `\r\n` is a line of its own for lineStart, which has no dash in it
            from = lineStart(from - 1)
        }
    }

    private fun isDashAt(
        lineStart: Int,
        column: Int,
    ): Boolean {
        if (text[lineStart + column] != '-') return false
        for (i in lineStart until lineStart + column) if (text[i] != ' ' && text[i] != '-') return false
        return true
    }

    /** The offset where the line of [offset] starts. */
    private fun lineStart(offset: Int): Int {
        var i = offset
        while (i > 0 && text[i - 1] != '\n' && text[i - 1] != '\r') i--
        return i
    }

    private fun grow() {
        val size = depth * 2
        open = open.copyOf(size)
        items = items.copyOf(size)
        keyStart = keyStart.copyOf(size)
        keyEnd = keyEnd.copyOf(size)
        keyName = keyName.copyOf(size)
        bracketed = bracketed.copyOf(size)
        dashColumn = dashColumn.copyOf(size)
        mapping = mapping.copyOf(size)
        expectKey = expectKey.copyOf(size)
    }
}
