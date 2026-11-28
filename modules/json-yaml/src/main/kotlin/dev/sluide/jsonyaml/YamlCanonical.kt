package dev.sluide.jsonyaml

import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.events.AliasEvent
import org.yaml.snakeyaml.events.CollectionEndEvent
import org.yaml.snakeyaml.events.DocumentEndEvent
import org.yaml.snakeyaml.events.DocumentStartEvent
import org.yaml.snakeyaml.events.Event
import org.yaml.snakeyaml.events.MappingStartEvent
import org.yaml.snakeyaml.events.ScalarEvent
import org.yaml.snakeyaml.events.SequenceStartEvent
import java.io.StringReader

/**
 * The data of a YAML text for the Sort Keys re-check, read from SnakeYAML's events (never composed: an alias is a leaf
 * named by its anchor, so a billion laughs costs what its text costs): the [CanonicalHash] of every value, style, tag
 * and anchor with the keys of a mapping as a set, and the aliases that no anchor of their document precedes.
 */
internal class YamlCanonical {
    private val hash = CanonicalHash()
    private val anchors = HashSet<String>()

    /** The names of the aliases without an earlier anchor in their document, in text order. */
    val undefinedAliases = ArrayList<String>()

    /** The fingerprint of everything read so far. */
    fun result(): Long = hash.result()

    fun accept(event: Event) {
        when (event) {
            is DocumentStartEvent -> {
                anchors.clear()
                hash.open(false, "D${event.explicit}|${event.version}|${event.tags}")
            }

            is DocumentEndEvent -> {
                hash.close()
            }

            is ScalarEvent -> {
                event.anchor?.let(anchors::add)
                hash.leaf("S${event.scalarStyle}|${event.tag}|${event.anchor}", event.value, 0, event.value.length)
            }

            is AliasEvent -> {
                if (event.anchor !in anchors) undefinedAliases.add(event.anchor)
                hash.leaf("A", event.anchor, 0, event.anchor.length)
            }

            is MappingStartEvent -> {
                event.anchor?.let(anchors::add)
                hash.open(true, "M${event.isFlow}|${event.tag}|${event.anchor}")
            }

            is SequenceStartEvent -> {
                event.anchor?.let(anchors::add)
                hash.open(false, "Q${event.isFlow}|${event.tag}|${event.anchor}")
            }

            is CollectionEndEvent -> {
                hash.close()
            }

            else -> {}
        }
    }

    /** True when [of] stopped at a cancel; what it read is not the whole text. */
    var stopped = false
        private set

    companion object {
        private const val CANCEL_INTERVAL = 1024

        /** Reads all of [text] (or until [cancelled] says true, asked every 1024 events); null when it is not valid YAML. */
        fun of(
            text: String,
            cancelled: () -> Boolean = { false },
        ): YamlCanonical? {
            val canonical = YamlCanonical()
            try {
                var events = 0
                for (event in Yaml(YamlChecks.options()).parse(StringReader(text))) {
                    if (++events % CANCEL_INTERVAL == 0 && cancelled()) {
                        canonical.stopped = true
                        break
                    }
                    canonical.accept(event)
                }
            } catch (_: YAMLException) {
                return null
            }
            return canonical
        }
    }
}
