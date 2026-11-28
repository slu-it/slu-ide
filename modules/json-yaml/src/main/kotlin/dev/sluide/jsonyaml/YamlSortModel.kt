package dev.sluide.jsonyaml

import org.yaml.snakeyaml.DumperOptions.ScalarStyle
import org.yaml.snakeyaml.events.AliasEvent
import org.yaml.snakeyaml.events.CollectionEndEvent
import org.yaml.snakeyaml.events.CollectionStartEvent
import org.yaml.snakeyaml.events.DocumentStartEvent
import org.yaml.snakeyaml.events.Event
import org.yaml.snakeyaml.events.MappingStartEvent
import org.yaml.snakeyaml.events.ScalarEvent

/**
 * Reads SnakeYAML's events (never composed: aliases stay leaves) and plans every mapping that has to move: [roots] are
 * the planned groups outside any other planned group, in text order. With a [selection] it also finds the smallest
 * value that covers it ([scopeStart], [scopeEnd], [scopeGroups]). The nesting is at most [YamlChecks.MAX_DEPTH] deep.
 */
internal class YamlSortModel(
    private val text: String,
    private val offsets: YamlOffsets,
    private val selection: FormatScope?,
    private val tracker: CaretTracker,
) {
    val roots = ArrayList<SortGroup>()
    var scopeStart = -1
        private set
    var scopeEnd = -1
        private set
    var scopeGroups: List<SortGroup> = emptyList()
        private set

    private enum class Position { ROOT, KEY, VALUE, ITEM }

    private class Frame(
        val map: Boolean,
        val flow: Boolean,
        val start: Int,
        val openEnd: Int,
        val position: Position,
    ) {
        val members = ArrayList<SortMember>()
        var nested: MutableList<SortGroup> = ArrayList()
        var expectKey = true
        var keyStart = 0
        var keyEnd = 0
        var key = ""
        var merge = false
        var scalarKeys = true
        var lastEnd = -1
    }

    private val frames = ArrayList<Frame>()
    private val tokenize: (
        Int,
        Int,
        GapTokens,
    ) -> Unit = { from, to, tokens -> YamlSortText.gapTokens(text, from, to, tokens) }

    /** True once a collection would nest deeper than the limit; the walk must stop. */
    var tooDeep = false
        private set

    /** Takes the next event in order; false when the walk must stop (the depth limit). */
    fun accept(event: Event): Boolean {
        when (event) {
            is DocumentStartEvent -> {
                frames.clear()
            }

            is ScalarEvent -> {
                scalar(event)
            }

            is AliasEvent -> {
                leaf(next(), offsets.offset(event.startMark), offsets.offset(event.endMark), null)
            }

            is CollectionStartEvent -> {
                if (frames.size >= YamlChecks.MAX_DEPTH) {
                    tooDeep = true
                    return false
                }
                val position = next()
                val start = offsets.offset(event.startMark)
                frames.add(
                    Frame(event is MappingStartEvent, event.isFlow, start, offsets.offset(event.endMark), position),
                )
            }

            is CollectionEndEvent -> {
                close(event)
            }

            else -> {}
        }
        return true
    }

    /** The position of the node that starts now in its parent; moves a mapping on to its next key or value. */
    private fun next(): Position {
        val frame = frames.lastOrNull() ?: return Position.ROOT
        if (!frame.map) return Position.ITEM
        val position = if (frame.expectKey) Position.KEY else Position.VALUE
        frame.expectKey = !frame.expectKey
        return position
    }

    private fun scalar(event: ScalarEvent) {
        val position = next()
        val start = offsets.offset(event.startMark)
        val end = offsets.offset(event.endMark)
        val block = event.scalarStyle == ScalarStyle.LITERAL || event.scalarStyle == ScalarStyle.FOLDED
        leaf(position, start, if (block) YamlSortText.trimBlockScalar(text, start, end) else end, event)
    }

    private fun leaf(
        position: Position,
        start: Int,
        end: Int,
        event: ScalarEvent?,
    ) {
        consider(position, start, end, emptyList())
        val parent = frames.lastOrNull() ?: return
        when (position) {
            Position.ITEM -> {
                parent.lastEnd = end
            }

            Position.KEY -> {
                setKey(parent, start, end, event)
            }

            Position.VALUE -> {
                // An empty value's mark lies behind the colon, or (without a colon) at the next token: ignore that.
                val empty = event != null && end == start && !(end > 0 && text[end - 1] == ':')
                addMember(parent, if (empty) parent.keyEnd else end)
            }

            Position.ROOT -> {}
        }
    }

    private fun setKey(
        parent: Frame,
        start: Int,
        end: Int,
        event: ScalarEvent?,
    ) {
        parent.keyStart = start
        parent.keyEnd = end
        if (event == null) {
            parent.scalarKeys = false
        } else {
            parent.key = event.value
            parent.merge = event.scalarStyle == ScalarStyle.PLAIN && event.value == "<<" && event.tag == null
        }
    }

    private fun addMember(
        parent: Frame,
        valueEnd: Int,
    ) {
        val rank = if (parent.merge) 0 else 1
        parent.members.add(
            SortMember(parent.key, rank, YamlSortText.explicitStart(text, parent.keyStart), valueEnd, parent.nested),
        )
        parent.nested = ArrayList()
        parent.lastEnd = valueEnd
        parent.key = ""
        parent.merge = false
    }

    private fun close(event: CollectionEndEvent) {
        val frame = frames.removeAt(frames.size - 1)
        val end =
            when {
                frame.flow -> offsets.offset(event.endMark)
                frame.lastEnd >= 0 -> frame.lastEnd
                else -> frame.start
            }
        val groups = if (frame.map) planMap(frame, offsets.offset(event.startMark)) else frame.nested
        childDone(frame, end, groups)
    }

    private fun childDone(
        frame: Frame,
        end: Int,
        groups: MutableList<SortGroup>,
    ) {
        consider(frame.position, frame.start, end, groups)
        val parent = frames.lastOrNull()
        if (parent == null) {
            roots.addAll(groups)
            return
        }
        if (parent.nested.isEmpty()) parent.nested = groups else parent.nested.addAll(groups)
        when (frame.position) {
            Position.ITEM -> {
                parent.lastEnd = end
            }

            Position.KEY -> {
                parent.keyStart = frame.start
                parent.keyEnd = end
                parent.scalarKeys = false
            }

            Position.VALUE -> {
                addMember(parent, end)
            }

            Position.ROOT -> {}
        }
    }

    /** The smallest value covering the selection: the innermost one ends first, so an equal start does not replace it. */
    private fun consider(
        position: Position,
        start: Int,
        end: Int,
        groups: List<SortGroup>,
    ) {
        val sel = selection ?: return
        if (position == Position.KEY || start > sel.start || sel.end > end || start <= scopeStart) return
        scopeStart = start
        scopeEnd = end
        scopeGroups = ArrayList(groups)
    }

    /** The groups a mapping leaves behind: its own planned group, or those of its members when it stays as it is. */
    private fun planMap(
        frame: Frame,
        closeStart: Int,
    ): MutableList<SortGroup> {
        val members = frame.members
        if (!frame.scalarKeys || members.size < 2) return ContainerPlan.flatten(members)
        val order = ContainerPlan.order(members) ?: return ContainerPlan.flatten(members)
        if (frame.flow) {
            ContainerPlan.resolve(text, members, tokenize, frame.openEnd, closeStart, -1)
            return mutableListOf(ContainerPlan.planCommas(text, members, order, frame.openEnd, closeStart, tracker))
        }
        val lineEnd = YamlSortText.lineEnd(text, members.last().valueEnd, text.length)
        ContainerPlan.resolve(
            text,
            members,
            tokenize,
            -1,
            lineEnd,
            YamlSortText.attachedAbove(text, members[0].keyStart),
        )
        return mutableListOf(ContainerPlan.planBlock(members, order, tracker))
    }
}
