package dev.sluide.jsonyaml

import org.yaml.snakeyaml.DumperOptions.ScalarStyle
import org.yaml.snakeyaml.events.AliasEvent
import org.yaml.snakeyaml.events.CollectionEndEvent
import org.yaml.snakeyaml.events.CollectionStartEvent
import org.yaml.snakeyaml.events.DocumentEndEvent
import org.yaml.snakeyaml.events.DocumentStartEvent
import org.yaml.snakeyaml.events.Event
import org.yaml.snakeyaml.events.MappingStartEvent
import org.yaml.snakeyaml.events.ScalarEvent

/**
 * Builds one [JsonDocument] per YAML document from SnakeYAML's events, one event at a time; the open collections are
 * a list. A block collection ends at the end of its last child, a flow collection after its closing bracket. An alias
 * is never expanded, a key that is an alias is named `*name` and a key that is a collection by its source text.
 */
internal class YamlTreeBuilder(
    private val text: String,
    private val offsets: YamlOffsets,
) {
    private class Frame(
        val mapping: Boolean,
        val start: Int,
        val bracketed: Boolean,
    ) {
        val members = ArrayList<JsonMember>()
        val items = ArrayList<JsonValue>()
        var expectKey = true
        var key = ""
        var keyStart = 0
        var keyEnd = 0
    }

    val documents = ArrayList<JsonDocument>()
    private val frames = ArrayList<Frame>()
    private var root: JsonValue? = null
    private var contentStart = 0

    /** Collections nested in a complex key that are being skipped, and where the outer one started. */
    private var skipped = 0
    private var skippedStart = 0
    private var skippedFlow = false

    /** Where the last node ended, which is where a block collection ends. */
    private var lastEnd = 0

    /** False when the walk must stop (the depth limit). */
    fun accept(event: Event): Boolean {
        when (event) {
            is DocumentStartEvent -> {
                root = null
                skipped = 0
                contentStart = offsets.offset(event.endMark)
                lastEnd = contentStart
            }

            is DocumentEndEvent -> {
                documents.add(documentOf())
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

    private fun documentOf(): JsonDocument {
        val value = root ?: return JsonDocument(null, contentStart, contentStart)
        return JsonDocument(value, value.start, value.end)
    }

    private fun scalar(event: ScalarEvent) {
        val start = offsets.offset(event.startMark)
        var end = offsets.offset(event.endMark)
        if (event.scalarStyle == ScalarStyle.LITERAL || event.scalarStyle == ScalarStyle.FOLDED) {
            // the end mark is after the trailing line breaks; the start (`|`, `>`, anchor or tag) is not white space
            while (text[end - 1].isWhitespace()) end--
        }
        lastEnd = end
        if (skipped > 0) return
        if (expectsKey()) {
            takeKey(event.value, afterProperties(start, end), end)
            return
        }
        // an empty document has no root
        if (frames.isEmpty() && start == end) return
        deliver(JsonScalar(start, end, YamlScalarKinds.of(event), event.value))
    }

    /** The start of the node at `[start, end)` behind its anchor and tag (`&x`, `!!str`), which come first. */
    private fun afterProperties(
        start: Int,
        end: Int,
    ): Int {
        var i = start
        while (i < end && (text[i] == '&' || text[i] == '!')) {
            while (i < end && !text[i].isWhitespace()) i++
            i = skipBlanksAndComments(i, end)
        }
        return i
    }

    /** The first offset from [from] on that is neither white space nor in a `#` comment, at most [end]. */
    private fun skipBlanksAndComments(
        from: Int,
        end: Int,
    ): Int {
        var i = from
        while (i < end) {
            when {
                text[i].isWhitespace() -> {
                    i++
                }

                text[i] == '#' -> {
                    while (i < end && text[i] != '\n' && text[i] != '\r') i++
                }

                else -> {
                    return i
                }
            }
        }
        return i
    }

    private fun alias(event: AliasEvent) {
        val start = offsets.offset(event.startMark)
        val end = offsets.offset(event.endMark)
        lastEnd = end
        if (skipped > 0) return
        if (expectsKey()) {
            takeKey("*${event.anchor}", start, end)
            return
        }
        deliver(JsonScalar(start, end, ScalarKind.ALIAS, event.anchor))
    }

    private fun collectionStart(event: CollectionStartEvent): Boolean {
        val start = offsets.offset(event.startMark)
        if (frames.size + skipped >= YamlChecks.MAX_DEPTH) return false
        if (skipped > 0 || expectsKey()) {
            if (skipped == 0) {
                skippedStart = start
                skippedFlow = event.isFlow
            }
            skipped++
            return true
        }
        val mapping = event is MappingStartEvent
        val bracketed = event.isFlow && (!mapping || text[offsets.offset(event.endMark) - 1] == '{')
        frames.add(Frame(mapping, start, bracketed))
        return true
    }

    private fun collectionEnd(event: CollectionEndEvent) {
        if (skipped > 0) {
            skipped--
            if (skipped == 0) {
                val end = if (skippedFlow) offsets.offset(event.endMark) else lastEnd
                lastEnd = end
                val keyStart = afterProperties(skippedStart, end)
                takeKey(text.substring(keyStart, end), keyStart, end)
            }
            return
        }
        val frame = frames.removeAt(frames.lastIndex)
        val end = if (frame.bracketed) offsets.offset(event.endMark) else lastEnd
        lastEnd = end
        deliver(
            if (frame.mapping) {
                JsonObject(
                    frame.start,
                    end,
                    frame.members,
                )
            } else {
                JsonArray(frame.start, end, frame.items)
            },
        )
    }

    private fun expectsKey(): Boolean = frames.lastOrNull()?.let { it.mapping && it.expectKey } ?: false

    private fun takeKey(
        key: String,
        start: Int,
        end: Int,
    ) {
        val frame = frames.last()
        frame.expectKey = false
        frame.key = key
        frame.keyStart = start
        frame.keyEnd = end
    }

    private fun deliver(value: JsonValue) {
        val frame = frames.lastOrNull()
        when {
            frame == null -> {
                root = value
            }

            frame.mapping -> {
                frame.members.add(JsonMember(frame.key, frame.keyStart, frame.keyEnd, value))
                frame.expectKey = true
            }

            else -> {
                frame.items.add(value)
            }
        }
    }
}
