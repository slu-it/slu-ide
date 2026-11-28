package dev.sluide.jsonyaml

import org.yaml.snakeyaml.events.CollectionEndEvent
import org.yaml.snakeyaml.events.Event
import org.yaml.snakeyaml.events.MappingStartEvent
import org.yaml.snakeyaml.events.SequenceStartEvent

/** Walks SnakeYAML's events in order and collects [findings]; feeds one event at a time. */
internal class YamlEventWalk(
    private val text: String,
    private val offsets: YamlOffsets,
) {
    val findings = ArrayList<Finding>()

    private var depth = 0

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
            is MappingStartEvent, is SequenceStartEvent -> {
                if (depth >= YamlChecks.MAX_DEPTH) {
                    syntax(offsets.offset(event.startMark), "nested deeper than ${YamlChecks.MAX_DEPTH} levels")
                    return false
                }
                depth++
            }

            is CollectionEndEvent -> {
                depth--
            }

            else -> {}
        }
        return true
    }
}
