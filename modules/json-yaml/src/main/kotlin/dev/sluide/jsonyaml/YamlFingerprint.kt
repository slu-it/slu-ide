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
import org.yaml.snakeyaml.events.ScalarEvent
import org.yaml.snakeyaml.events.StreamEndEvent
import org.yaml.snakeyaml.events.StreamStartEvent
import java.io.StringReader

/** What a YAML text means, as two hashes: its events without marks, and its comments with the node each precedes. */
internal data class YamlMeaning(
    val events: Long,
    val comments: Long,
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
    private var events = SEED
    private val nodeStarts = YamlInts()
    private val leafStarts = YamlInts()
    private val leafEnds = YamlInts()

    fun add(
        event: Event,
        start: Int,
        end: Int,
    ) {
        if (event is StreamStartEvent || event is StreamEndEvent) return
        events = mix(events, hash(event))
        if (event is ScalarEvent || event is AliasEvent || event is CollectionStartEvent) nodeStarts.add(start)
        if ((event is ScalarEvent || event is AliasEvent) && end > start) {
            leafStarts.add(start)
            leafEnds.add(end)
        }
    }

    fun meaning(): YamlMeaning {
        var comments = SEED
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
                    comments = mix(comments, text(p, trimmed))
                    comments = mix(comments, (nodeStarts.lastBelow(p + 1) + 1).toLong())
                    p = lineEnd
                } else {
                    p++
                }
            }
            if (k < leafStarts.size) position = leafEnds[k]
        }
        return YamlMeaning(events, comments)
    }

    private fun text(
        from: Int,
        to: Int,
    ): Long {
        var h = SEED
        for (i in from until to) h = (h xor text[i].code.toLong()) * PRIME
        return h
    }

    companion object {
        private const val SEED = 1469598103934665603L
        private const val PRIME = 1099511628211L
        private const val CANCEL_INTERVAL = 1024

        private fun mix(
            h: Long,
            x: Long,
        ): Long {
            var z = (h xor x) * -0x61c8864680b583ebL
            z = z xor (z ushr 31)
            return z * PRIME + 0x2545F4914F6CDD1DL
        }

        private fun str(
            h: Long,
            s: String?,
        ): Long {
            if (s == null) return mix(h, -1L)
            var v = SEED
            for (c in s) v = (v xor c.code.toLong()) * PRIME
            return mix(mix(h, v), s.length.toLong())
        }

        private fun hash(event: Event): Long =
            when (event) {
                is ScalarEvent -> {
                    var h = str(str(mix(SEED, 1), event.anchor), event.tag)
                    h =
                        mix(
                            h,
                            (if (event.implicit.canOmitTagInPlainScalar()) 1L else 0L) +
                                2 * (if (event.implicit.canOmitTagInNonPlainScalar()) 1L else 0L),
                        )
                    str(str(h, event.scalarStyle.name), event.value)
                }

                is AliasEvent -> {
                    str(mix(SEED, 2), event.anchor)
                }

                is CollectionStartEvent -> {
                    val h =
                        str(
                            str(
                                mix(SEED, if (event is org.yaml.snakeyaml.events.MappingStartEvent) 3 else 4),
                                event.anchor,
                            ),
                            event.tag,
                        )
                    mix(
                        mix(h, if (event.implicit) 1L else 0L),
                        event.flowStyle.name
                            .hashCode()
                            .toLong(),
                    )
                }

                is CollectionEndEvent -> {
                    mix(SEED, if (event is MappingEndEvent) 5 else 6)
                }

                is DocumentStartEvent -> {
                    str(str(mix(SEED, if (event.explicit) 7 else 8), event.version?.name), event.tags?.toString())
                }

                is DocumentEndEvent -> {
                    mix(SEED, if (event.explicit) 9 else 10)
                }

                else -> {
                    0L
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
