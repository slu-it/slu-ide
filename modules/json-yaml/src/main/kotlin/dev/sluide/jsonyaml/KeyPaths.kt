package dev.sluide.jsonyaml

import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.error.YAMLException
import java.io.StringReader

object KeyPaths {
    private const val CANCEL_INTERVAL = 1024

    /**
     * The index of the JSON [text] in [dialect]: everything before the first syntax error (per line for JSON Lines),
     * or null when [cancelled] says so (asked like the parser does, every 1024 tokens and lines).
     */
    fun json(
        text: String,
        dialect: JsonDialect,
        cancelled: () -> Boolean = { false },
    ): KeyPathIndex? {
        val builder = JsonKeyPathBuilder(text)
        val parser = JsonParser(text, builder, cancelled)
        val bom = JsonLines.bomLength(text)
        var stopped = false
        if (dialect == JsonDialect.LINES) {
            JsonLines.forEach(text) { from, to, line ->
                stopped =
                    (!isBlank(text, from, to) && !builder.document(parser, from, to, line)) ||
                    ((line + 1) % CANCEL_INTERVAL == 0 && cancelled())
                !stopped
            }
        } else if (!isBlank(text, bom, text.length)) {
            stopped = !builder.document(parser, bom, text.length, 0)
        }
        if (stopped) return null
        return builder.index()
    }

    /**
     * The index of the YAML [text]: the events before the first syntax error (open collections end there) and above
     * the depth limit, over the stream as [YamlChecks] reads it; null when [cancelled] says so (asked every 1024
     * events). Aliases are never expanded.
     */
    fun yaml(
        text: String,
        cancelled: () -> Boolean = { false },
    ): KeyPathIndex? {
        val offsets = YamlOffsets(text)
        val builder = YamlKeyPathBuilder(text, offsets)
        try {
            var events = 0
            for (event in Yaml(YamlChecks.options()).parse(StringReader(text))) {
                if (++events % CANCEL_INTERVAL == 0 && cancelled()) return null
                if (!builder.accept(event)) break
            }
        } catch (e: YAMLException) {
            builder.truncate(yamlProblem(e, offsets, text.length).offset)
        } catch (_: NumberFormatException) {
            // SnakeYAML: an escape cut off at the end of the text, or a \U above 7FFFFFFF; the nodes before it count
            builder.truncate(text.length)
        }
        return builder.index()
    }

    private fun isBlank(
        text: String,
        from: Int,
        to: Int,
    ): Boolean {
        for (i in from until to) if (!text[i].isWhitespace()) return false
        return true
    }
}

/** Fills a [NodeTable] from the parser's events, one document after the other. */
private class JsonKeyPathBuilder(
    private val text: String,
) : JsonHandler {
    private val table = NodeTable()
    private val docs = Documents()

    /** The open containers' nodes, and how many items each array has had. */
    private var open = IntArray(16)
    private var items = IntArray(16)
    private var depth = 0
    private var keyStart = -1
    private var keyEnd = -1

    /** Parses one document; false when the parser was cancelled. */
    fun document(
        parser: JsonParser,
        from: Int,
        to: Int,
        line: Int,
    ): Boolean {
        docs.add(from, line)
        depth = 0
        keyStart = -1
        val error = parser.parse(from, to)
        if (parser.stopped) return false
        error?.let { while (depth > 0) table.close(open[--depth], it.start) }
        return true
    }

    fun index() =
        KeyPathIndex(table, docs) { node ->
            PathSegment.Key(JsonStrings.decode(text, table.start(node), table.keyEnd(node)))
        }

    override fun key(
        start: Int,
        end: Int,
    ) {
        keyStart = start
        keyEnd = end
    }

    override fun beginObject(start: Int) {
        push(add(start))
    }

    override fun beginArray(start: Int) {
        push(add(start))
    }

    override fun endObject(end: Int) {
        table.close(open[--depth], end)
    }

    override fun endArray(end: Int) {
        table.close(open[--depth], end)
    }

    override fun value(
        start: Int,
        end: Int,
    ) {
        table.close(add(start), end)
    }

    /** Adds the node of the value starting at [valueStart]: a root, a member (after [key]) or an array item. */
    private fun add(valueStart: Int): Int {
        if (depth == 0) {
            val root = table.add(valueStart, -1, -1, -1)
            docs.setRoot(docs.size - 1, root)
            return root
        }
        val parent = open[depth - 1]
        if (keyStart < 0) return table.add(valueStart, parent, -1, items[depth - 1]++)
        val member = table.add(keyStart, parent, keyEnd, -1)
        keyStart = -1
        return member
    }

    private fun push(node: Int) {
        if (depth == open.size) {
            open = open.copyOf(depth * 2)
            items = items.copyOf(depth * 2)
        }
        open[depth] = node
        items[depth] = 0
        depth++
    }
}
