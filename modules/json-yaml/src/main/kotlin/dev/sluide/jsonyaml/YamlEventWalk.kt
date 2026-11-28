package dev.sluide.jsonyaml

import org.yaml.snakeyaml.events.AliasEvent
import org.yaml.snakeyaml.events.CollectionEndEvent
import org.yaml.snakeyaml.events.DocumentStartEvent
import org.yaml.snakeyaml.events.Event
import org.yaml.snakeyaml.events.MappingStartEvent
import org.yaml.snakeyaml.events.NodeEvent
import org.yaml.snakeyaml.events.ScalarEvent
import org.yaml.snakeyaml.events.SequenceStartEvent

/** Walks SnakeYAML's events in order and collects [findings]; feeds one event at a time. */
internal class YamlEventWalk(
    private val text: String,
    private val offsets: YamlOffsets,
) {
    val findings = ArrayList<Finding>()

    /** An open collection; a mapping alternates between expecting a key and a value. */
    private class Frame(
        val mapping: Boolean,
    ) {
        var expectKey = true
        val keys = HashSet<String>()
    }

    private enum class Position { ROOT, KEY, VALUE, ITEM }

    private val frames = ArrayList<Frame>()

    /** The anchors seen so far in the current document. */
    private val anchors = HashSet<String>()

    /** Whether the current document has a `%YAML 1.2` directive. */
    private var yaml12 = false

    /** A syntax error at [offset], one character wide (empty at the end of the text). */
    fun syntax(
        offset: Int,
        message: String,
    ) {
        val end = if (offset >= text.length) text.length else offset + Character.charCount(text.codePointAt(offset))
        findings.add(Finding(offset, end, FindingSeverity.ERROR, message, "syntax"))
    }

    /** False when the walk must stop (the depth limit). */
    fun accept(event: Event): Boolean {
        when (event) {
            is DocumentStartEvent -> {
                frames.clear()
                anchors.clear()
            }

            is AliasEvent -> {
                if (event.anchor !in anchors) {
                    add(event, "undefined-alias", "No anchor &${event.anchor} before this alias in the document.")
                }
                advance()
            }

            is ScalarEvent -> {
                event.anchor?.let(anchors::add)
                if (advance() == Position.KEY) key(event)
            }

            is MappingStartEvent, is SequenceStartEvent -> {
                if (frames.size >= YamlChecks.MAX_DEPTH) {
                    syntax(offsets.offset(event.startMark), "nested deeper than ${YamlChecks.MAX_DEPTH} levels")
                    return false
                }
                (event as NodeEvent).anchor?.let(anchors::add)
                advance()
                frames.add(Frame(event is MappingStartEvent))
            }

            is CollectionEndEvent -> {
                frames.removeLastOrNull()
            }

            else -> {}
        }
        return true
    }

    /** The position of the node that starts now, in its parent; moves a mapping on to its next key or value. */
    private fun advance(): Position {
        val frame = frames.lastOrNull() ?: return Position.ROOT
        if (!frame.mapping) return Position.ITEM
        val position = if (frame.expectKey) Position.KEY else Position.VALUE
        frame.expectKey = !frame.expectKey
        return position
    }

    private fun key(event: ScalarEvent) {
        val identity = YamlKeyIdentity.identity(event) ?: return
        if (frames.last().keys.add(identity)) return
        add(
            event,
            "duplicate-key",
            "Duplicate key ${quotedKey(event.value)}: YAML does not allow it, and kubectl and go-yaml refuse the file.",
        )
    }

    private fun add(
        event: Event,
        code: String,
        message: String,
    ) {
        findings.add(
            Finding(
                offsets.offset(event.startMark),
                offsets.offset(event.endMark),
                FindingSeverity.ERROR,
                message,
                code,
            ),
        )
    }
}
