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
    private val tokenize: (Int, Int, GapTokens) -> Unit = { from, to, tokens -> gapTokens(from, to, tokens) }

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
        leaf(position, start, if (block) trimBlockScalar(start, end) else end, event)
    }

    /** A block scalar's end mark lies behind its trailing blank lines; the content ends on the last non-blank line. */
    private fun trimBlockScalar(
        start: Int,
        end: Int,
    ): Int {
        var q = end
        while (q > start && text[q - 1].isWhitespace()) q--
        while (q < end && text[q] != '\n' && text[q] != '\r') q++
        return q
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
        parent.members.add(SortMember(parent.key, rank, contentStart(parent.keyStart), valueEnd, parent.nested))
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
        val lineEnd = lineEnd(members.last().valueEnd, text.length)
        ContainerPlan.resolve(text, members, tokenize, -1, lineEnd, attachedAbove(members[0].keyStart))
        return mutableListOf(ContainerPlan.planBlock(members, order, tracker))
    }

    /** The start of an explicit key's `?` indicator before [keyStart], else [keyStart]. */
    private fun contentStart(keyStart: Int): Int {
        var p = keyStart - 1
        while (p >= 0 && text[p].isWhitespace()) p--
        if (p < 0 || p + 1 >= keyStart || text[p] != '?') return keyStart
        var before = p - 1
        while (before >= 0 && (text[before] == ' ' || text[before] == '\t')) before--
        val flowStart = before >= 0 && (text[before] == '{' || text[before] == ',')
        return if (flowStart || onlyDashesBefore(p)) p else keyStart
    }

    /** Whether only blanks and block sequence dashes stand before [p] on its line. */
    private fun onlyDashesBefore(p: Int): Boolean {
        var i = p - 1
        while (i >= 0 && text[i] != '\n' && text[i] != '\r') {
            if (text[i] != ' ' && text[i] != '\t' && text[i] != '-') return false
            i--
        }
        return true
    }

    /** The start of the own-line comments directly above the key at [keyStart] (no blank line between), else it. */
    private fun attachedAbove(keyStart: Int): Int {
        var lineStart = text.lastIndexOf('\n', keyStart - 1) + 1
        for (i in lineStart until keyStart) if (text[i] != ' ' && text[i] != '\t') return keyStart
        var attach = keyStart
        while (lineStart > 0) {
            var previousEnd = lineStart - 1
            if (previousEnd > 0 && text[previousEnd - 1] == '\r') previousEnd--
            val previousStart = text.lastIndexOf('\n', previousEnd - 1) + 1
            var q = previousStart
            while (q < previousEnd && (text[q] == ' ' || text[q] == '\t')) q++
            if (q >= previousEnd || text[q] != '#') break
            attach = q
            lineStart = previousStart
        }
        return attach
    }

    private fun lineEnd(
        from: Int,
        to: Int,
    ): Int {
        var p = from
        while (p < to && text[p] != '\n' && text[p] != '\r') p++
        return p
    }

    /** The comments and commas in a gap between members; anything else ends the list. */
    private fun gapTokens(
        from: Int,
        to: Int,
        into: GapTokens,
    ) {
        into.clear()
        var p = from
        while (p < to) {
            val c = text[p]
            when {
                c == ',' -> {
                    into.add(p, p + 1, GapTokens.COMMA)
                    p++
                }

                c == '#' -> {
                    val end = lineEnd(p, to)
                    into.add(p, end, GapTokens.LINE)
                    p = end
                }

                c.isWhitespace() -> {
                    p++
                }

                else -> {
                    return
                }
            }
        }
    }
}
