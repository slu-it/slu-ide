package dev.sluide.jsonyaml

import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.events.AliasEvent
import org.yaml.snakeyaml.events.CollectionEndEvent
import org.yaml.snakeyaml.events.CollectionStartEvent
import org.yaml.snakeyaml.events.DocumentEndEvent
import org.yaml.snakeyaml.events.DocumentStartEvent
import org.yaml.snakeyaml.events.Event
import org.yaml.snakeyaml.events.MappingEndEvent
import org.yaml.snakeyaml.events.MappingStartEvent
import org.yaml.snakeyaml.events.ScalarEvent
import java.io.StringReader
import java.security.MessageDigest
import java.util.HexFormat

/** What a YAML text means, as two digests: its events without marks, and its comments with the node each precedes. */
internal data class YamlMeaning(
    val events: String,
    val comments: String,
)

/**
 * Builds the [YamlMeaning] of a text from its events: kinds, scalar values and styles, implicit flags, tags, anchors,
 * aliases, collection styles and document markers (the events part); comment texts in order, each with the number of
 * nodes that start before it (the comments part). Comments are the `#` that starts a line or follows whitespace
 * outside every scalar. Two layouts of the same data have the same meaning, so the re-check of a format compares them.
 */
internal class YamlFingerprint(
    private val text: String,
) {
    private val events = MessageDigest.getInstance("SHA-256")
    private val nodeStarts = YamlInts()
    private val leafStarts = YamlInts()
    private val leafEnds = YamlInts()

    fun add(
        event: Event,
        start: Int,
        end: Int,
    ) {
        val description = describe(event) ?: return
        events.update(description.toByteArray())
        if (event is ScalarEvent || event is AliasEvent || event is CollectionStartEvent) nodeStarts.add(start)
        if ((event is ScalarEvent || event is AliasEvent) && end > start) {
            leafStarts.add(start)
            leafEnds.add(end)
        }
    }

    fun meaning(): YamlMeaning {
        val comments = MessageDigest.getInstance("SHA-256")
        var position = 0
        for (k in 0..leafStarts.size) {
            val until = if (k < leafStarts.size) leafStarts[k] else text.length
            var p = position
            while (p < until) {
                if (text[p] == '#' && (p == 0 || text[p - 1].isWhitespace())) {
                    var lineEnd = p
                    while (lineEnd < text.length && text[lineEnd] != '\n' && text[lineEnd] != '\r') lineEnd++
                    var trimmed = lineEnd
                    while (text[trimmed - 1].isWhitespace()) trimmed--
                    val attached = nodeStarts.lastBelow(p + 1) + 1
                    comments.update("${text.substring(p, trimmed)}\u0000$attached\u0000".toByteArray())
                    p = lineEnd
                } else {
                    p++
                }
            }
            if (k < leafStarts.size) position = leafEnds[k]
        }
        val hex = HexFormat.of()
        return YamlMeaning(hex.formatHex(events.digest()), hex.formatHex(comments.digest()))
    }

    companion object {
        private const val CANCEL_INTERVAL = 1024

        /** The marks-free description of [event]; null for the events of the stream itself. */
        private fun describe(event: Event): String? =
            when (event) {
                is ScalarEvent -> {
                    val implicit = event.implicit
                    "S\u0000${event.anchor}\u0000${event.tag}\u0000${implicit.canOmitTagInPlainScalar()}" +
                        "\u0000${implicit.canOmitTagInNonPlainScalar()}\u0000${event.scalarStyle.name}" +
                        "\u0000${event.value}\u0000"
                }

                is AliasEvent -> {
                    "A\u0000${event.anchor}\u0000"
                }

                is CollectionStartEvent -> {
                    val kind = if (event is MappingStartEvent) "M" else "Q"
                    "$kind\u0000${event.anchor}\u0000${event.tag}\u0000${event.implicit}\u0000" +
                        "${event.flowStyle.name}\u0000"
                }

                is CollectionEndEvent -> {
                    if (event is MappingEndEvent) "m\u0000" else "q\u0000"
                }

                is DocumentStartEvent -> {
                    "D\u0000${event.explicit}\u0000${event.version}\u0000${event.tags}\u0000"
                }

                is DocumentEndEvent -> {
                    "d\u0000${event.explicit}\u0000"
                }

                else -> {
                    null
                }
            }

        /** The meaning of [text]; null when it does not parse or [cancelled] says true. */
        fun of(
            text: String,
            cancelled: () -> Boolean,
        ): YamlMeaning? {
            val offsets = YamlOffsets(text)
            val fingerprint = YamlFingerprint(text)
            try {
                var count = 0
                for (event in Yaml(YamlChecks.options()).parse(StringReader(text))) {
                    if (++count % CANCEL_INTERVAL == 0 && cancelled()) return null
                    fingerprint.add(event, offsets.offset(event.startMark), offsets.offset(event.endMark))
                }
            } catch (_: YAMLException) {
                return null
            }
            return fingerprint.meaning()
        }
    }
}
