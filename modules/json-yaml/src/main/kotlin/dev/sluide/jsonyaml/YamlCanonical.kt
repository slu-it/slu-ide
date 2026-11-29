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
 * The data of a YAML text for the Sort Keys re-check, read from SnakeYAML's events, never composed: the [CanonicalHash]
 * of every value, style, tag and anchor with the entries of a mapping as a multiset, and the aliases that no anchor of
 * their document precedes. An alias is a leaf that stands for the node it points at (the latest anchor of its name, as
 * SnakeYAML's composer registers it when the node starts), so the text costs what it costs to read even for a billion
 * laughs. An alias to a collection that is still open is a recursive reference, hashed by how many levels up it is.
 */
internal class YamlCanonical {
    private val hash = CanonicalHash()

    /**
     * What an anchor name stands for: a finished node's fingerprint ([value]), or (when [open]) the open collection at
     * stack index [depth].
     */
    private class Def(
        val open: Boolean,
        val value: Long,
        val depth: Int,
        val selfReferencing: Boolean = false,
    )

    private val defs = HashMap<String, Def>()

    /** An open collection: its anchor name (null without one) and how many recursive references had been read. */
    private class Open(
        val anchor: String?,
        val recursions: Int,
    )

    private val stack = ArrayList<Open>()
    private var recursions = 0

    /**
     * True once an alias read a collection whose fingerprint holds a recursive reference. Such a fingerprint says
     * where the reference points only relative to the collection, so two of them under different outer anchors look
     * alike: whoever uses the fingerprint has to leave these texts alone.
     */
    var readsSelfReference = false
        private set

    /** The names of the aliases without an earlier anchor in their document, in text order. */
    val undefinedAliases = ArrayList<String>()

    /** The fingerprint of everything read so far. */
    fun result(): Long = hash.result()

    fun accept(event: Event) {
        when (event) {
            is DocumentStartEvent -> {
                defs.clear()
                hash.open(false, "D${event.version}")
            }

            is DocumentEndEvent -> {
                hash.close()
            }

            is ScalarEvent -> {
                val leaf =
                    hash.leaf(
                        "S${event.scalarStyle}|${event.tag}|${event.anchor}",
                        event.value,
                        0,
                        event.value.length,
                    )
                event.anchor?.let { defs[it] = Def(false, leaf, 0) }
            }

            is AliasEvent -> {
                val target = defs[event.anchor]
                if (target == null) undefinedAliases.add(event.anchor)
                // the alias is the node it points at, not its name: moving an anchor past a redefinition changes data
                if (target != null && target.selfReferencing) readsSelfReference = true
                if (target != null && target.open) recursions++
                val label =
                    when {
                        target == null -> "A?${event.anchor}"
                        target.open -> "R${stack.size - 1 - target.depth}"
                        else -> "A${target.value}"
                    }
                hash.leaf(label, "", 0, 0)
            }

            is MappingStartEvent -> {
                start(event.anchor)
                hash.open(true, "M${event.isFlow}|${event.tag}|${event.anchor}")
            }

            is SequenceStartEvent -> {
                start(event.anchor)
                hash.open(false, "Q${event.isFlow}|${event.tag}|${event.anchor}")
            }

            is CollectionEndEvent -> {
                val collection = hash.close()
                // an anchor inside the collection may have taken the name over: a name that is still open is ours,
                // as every collection inside has ended and replaced its own entry by a finished one
                val ended = stack.removeAt(stack.size - 1)
                ended.anchor?.let { name ->
                    if (defs[name]?.open == true) defs[name] = Def(false, collection, 0, recursions > ended.recursions)
                }
            }

            else -> {}
        }
    }

    /** A collection starts: its anchor is registered now, as an open collection that an inner anchor may replace. */
    private fun start(anchor: String?) {
        stack.add(Open(anchor, recursions))
        anchor?.let { defs[it] = Def(true, 0, stack.size - 1) }
    }

    /** True when [of] stopped at a cancel; what it read is not the whole text. */
    var stopped = false
        private set

    companion object {
        private const val CANCEL_INTERVAL = 1024

        /** Reads [text], until [cancelled] says true (asked every 1024 events); null when it is not valid YAML. */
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
