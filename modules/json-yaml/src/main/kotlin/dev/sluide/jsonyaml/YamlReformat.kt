package dev.sluide.jsonyaml

/** The changes to the gaps inside lines: `[start, end)` of the text becomes `text`; kept in text order. */
internal class YamlEdits {
    private val starts = YamlInts()
    private val ends = YamlInts()
    private val texts = ArrayList<String>()

    val size get() = starts.size

    fun add(
        start: Int,
        end: Int,
        text: String,
    ) {
        starts.add(start)
        ends.add(end)
        texts.add(text)
    }

    fun start(index: Int) = starts[index]

    fun end(index: Int) = ends[index]

    fun text(index: Int) = texts[index]
}

/** What the layout decided for each line: its new indentation, and the edits inside lines. */
internal class YamlLinePlan(
    val lines: YamlLines,
) {
    /** The new number of leading spaces of each line, -1 while undecided. */
    val lead = IntArray(lines.count) { -1 }
    val edits = YamlEdits()

    /** How a line is written: [NORMAL], [SHIFT], [VERBATIM] or [BLANK_SHIFT]. */
    val mode = ByteArray(lines.count)

    /** The shift of a [BLANK_SHIFT] line. */
    val delta = IntArray(lines.count)

    /** Lines whose end is inside a scalar: trailing whitespace is content. */
    val keepEol = BooleanArray(lines.count)

    /** Blank lines inside a scalar: content, never collapsed. */
    val keepBlank = BooleanArray(lines.count)

    /** Moves lines `[first, last]` by [shift] columns. */
    fun moveLines(
        first: Int,
        last: Int,
        shift: Int,
    ) {
        for (line in first..last) {
            lead[line] = maxOf(0, lead[line] + shift)
            delta[line] += shift
        }
    }

    companion object {
        /** A line that starts with its new indentation and the text after its first character. */
        const val NORMAL: Byte = 0

        /** A line inside a scalar: its leading spaces become [lead] spaces, the rest is copied. */
        const val SHIFT: Byte = 1

        /** A whitespace-only line inside a scalar that is not shifted. */
        const val VERBATIM: Byte = 2

        /** A whitespace-only line inside a block scalar: it keeps what is left of its spaces after the shift. */
        const val BLANK_SHIFT: Byte = 3
    }
}

/**
 * Decides the layout of a scanned text: where each block collection stands, and so the indentation of every line that
 * starts a key, a dash or a value, and the single spaces after `:` and `-`. Nothing is re-emitted: the text between
 * is copied as written.
 */
internal class YamlReformat(
    private val scan: YamlScan,
    private val unit: Int,
    private val cancelled: () -> Boolean,
) {
    private val text = scan.text
    private val lines = scan.lines
    val plan = YamlLinePlan(lines)

    /** An open block collection: [newCol] is where its keys or dashes go, [oldCol] where they were. */
    private class Frame(
        val mapping: Boolean,
        val newCol: Int,
        val oldCol: Int,
        val level: Level,
    ) {
        var expectKey = true
    }

    /** A block collection as the comments see it: the lines `[first, last]` it covers, at its old and new column. */
    private class Level(
        val first: Int,
        val oldCol: Int,
        val newCol: Int,
    ) {
        var last = Int.MAX_VALUE
    }

    private val levels = ArrayList<Level>()

    private enum class Role { ROOT, KEY, VALUE, ITEM }

    private val frames = ArrayList<Frame>()

    /** The plan, or null once [cancelled] says true (asked every 1024 steps). */
    fun run(): YamlLinePlan? {
        var i = 0
        var steps = 0
        while (i < scan.kind.size) {
            if (++steps % CANCEL_INTERVAL == 0 && cancelled()) return null
            i = step(i)
        }
        finish()
        return plan
    }

    private fun step(i: Int): Int {
        when (scan.kind[i]) {
            YamlEv.DOC_START -> {
                gapAfter(scan.end[i])
            }

            YamlEv.END -> {
                frames.removeLastOrNull()?.level?.last = lastLineBefore(scan.start[i])
            }

            else -> {
                val role = nextRole()
                val question = if (role == Role.KEY) explicitQuestion(i) else -1
                return if (question >= 0) explicitEntry(i, question) else node(i, role)
            }
        }
        return i + 1
    }

    private fun nextRole(): Role {
        val frame = frames.lastOrNull() ?: return Role.ROOT
        if (!frame.mapping) return Role.ITEM
        val role = if (frame.expectKey) Role.KEY else Role.VALUE
        frame.expectKey = !frame.expectKey
        return role
    }

    /** Lays out the node of event [i] in its [role]; returns the index of the next event after the node's start. */
    private fun node(
        i: Int,
        role: Role,
    ): Int {
        val parent = frames.lastOrNull()
        val start = scan.start[i]
        val content = scan.content[i]
        val dash = if (role == Role.ITEM) dashBefore(start) else -1
        if (dash >= 0) {
            setLead(dash, parent!!.newCol)
            gapAfter(dash + 1)
        }
        val block = scan.flags[i] and YamlEv.FLOW == 0 && (scan.kind[i] == YamlEv.MAP || scan.kind[i] == YamlEv.SEQ)
        val col =
            when {
                !block -> leafColumn(role, parent)
                else -> collectionColumn(i, role, parent, dash)
            }
        setLead(start, col)
        setLead(content, col)
        if (start < text.length && (text[start] == '&' || text[start] == '!')) gapsInProperties(start)
        markScalar(i, parent)
        var next = i + 1
        var nodeEnd = scan.end[i]
        if (block) {
            val level = Level(lines.lineOf(content), lines.column(content), col)
            levels.add(level)
            frames.add(Frame(scan.kind[i] == YamlEv.MAP, col, level.oldCol, level))
        } else if (scan.kind[i] == YamlEv.MAP || scan.kind[i] == YamlEv.SEQ) {
            next = skipFlow(i)
            nodeEnd = scan.end[next - 1]
            layoutFlow(i, next, nodeEnd)
        }
        keyColon(nodeEnd, scan.kind[i] == YamlEv.ALIAS)
        return next
    }

    /**
     * An empty node that no token introduced: SnakeYAML gives it the mark of the next token, in a later line. An empty
     * node after a `?`, a `:` or a `-` has its mark at the end of that one-character token.
     */
    private fun missingNode(event: Int): Boolean {
        val start = scan.start[event]
        return start == scan.end[event] &&
            !tokenAt(scan.questions, start - 1) && !tokenAt(scan.colons, start - 1) && !tokenAt(scan.dashes, start - 1)
    }

    /** The last line before the token at [offset], where a block collection ended. */
    private fun lastLineBefore(offset: Int) = if (offset >= text.length) lines.count - 1 else lines.lineOf(offset) - 1

    private fun tokenAt(
        tokens: YamlInts,
        offset: Int,
    ): Boolean {
        val index = tokens.lastBelow(offset + 1)
        return index >= 0 && tokens[index] == offset
    }

    /** The offset of the `?` that starts the entry whose key is event [i], or -1 for a key without one. */
    private fun explicitQuestion(i: Int): Int {
        val index = scan.questions.lastBelow(scan.start[i])
        if (index < 0) return -1
        val question = scan.questions[index]
        // a `?` before the end of the entry laid out last is inside that entry
        if (question < laidOutEnd) return -1
        // the blanks and comments after a `?` are walked once, however many keys follow it
        if (question != checkedQuestion) {
            checkedQuestion = question
            var p = question + 1
            while (p < text.length) {
                when {
                    text[p] == '#' && text[p - 1].isWhitespace() -> while (p < text.length && text[p] != '\n') p++
                    text[p].isWhitespace() -> p++
                    else -> break
                }
            }
            blanksEnd = p
        }
        return if (scan.start[i] == question + 1 || scan.start[i] == blanksEnd) question else -1
    }

    private var checkedQuestion = -1

    /** The end of the explicit entry laid out last: the keys after it belong to the mapping, not to that entry. */
    private var laidOutEnd = 0

    private var blanksEnd = 0

    /**
     * An entry with a `?` key: its lines are kept as written and move together with their mapping. Returns the index
     * of the event after the entry's value.
     */
    private fun explicitEntry(
        keyEvent: Int,
        question: Int,
    ): Int {
        val frame = frames.last()
        val delta = frame.newCol - frame.oldCol
        var end = 0
        var next = keyEvent
        repeat(2) {
            var depth = 0
            do {
                when (scan.kind[next]) {
                    YamlEv.MAP, YamlEv.SEQ -> depth++
                    YamlEv.END -> depth--
                }
                if (scan.kind[next] == YamlEv.SCALAR) {
                    if (scan.flags[next] and YamlEv.BLOCK_SCALAR == 0) protectScalar(next)
                    if (scan.flags[next] and YamlEv.BLOCK_SCALAR != 0) {
                        val from = lines.lineOf(scan.content[next])
                        for (line in from + 1..lines.lineOf(scan.end[next] - 1)) shiftLine(line, delta, 0, true)
                    }
                }
                val kind = scan.kind[next]
                // a block collection's end has no width and is skipped as a missing node; a flow one ends at its
                // bracket
                if (kind == YamlEv.SCALAR || kind == YamlEv.ALIAS || kind == YamlEv.END) {
                    if (!missingNode(next)) end = maxOf(end, scan.end[next])
                }
                next++
            } while (depth > 0)
        }
        frame.expectKey = true
        laidOutEnd = end
        for (line in lines.lineOf(question)..lines.lineOf(end - 1)) {
            if (plan.lead[line] < 0 && plan.mode[line] == YamlLinePlan.NORMAL) shiftLine(line, delta, 0, false)
        }
        return next
    }

    /** The lines of a scalar that starts in the middle of its first line: they shift with their owner. */
    private fun markScalar(
        i: Int,
        parent: Frame?,
    ) {
        val from = lines.lineOf(scan.content[i])
        val to = lines.lineOf(scan.end[i] - 1)
        if (scan.flags[i] and YamlEv.BLOCK_SCALAR != 0) {
            val delta = if (parent == null) 0 else parent.newCol - parent.oldCol
            for (line in from + 1..to) shiftLine(line, delta, 0, true)
        } else {
            val delta = if (plan.lead[from] >= 0) plan.lead[from] - lines.indent(from) else 0
            for (line in from until to) plan.keepEol[line] = true
            for (line in from + 1..to) shiftLine(line, delta, (parent?.newCol ?: -1) + 1, false)
        }
    }

    /** Marks [line] as inside a scalar, moved by [delta] but not left of [min]. */
    private fun shiftLine(
        line: Int,
        delta: Int,
        min: Int,
        block: Boolean,
    ) {
        plan.keepBlank[line] = true
        if (block) plan.keepEol[line] = true
        if (lines.isBlank(line)) {
            plan.mode[line] = if (block) YamlLinePlan.BLANK_SHIFT else YamlLinePlan.VERBATIM
            plan.delta[line] = delta
        } else {
            plan.mode[line] = YamlLinePlan.SHIFT
            plan.lead[line] = maxOf(min, lines.indent(line) + delta)
        }
    }

    private fun leafColumn(
        role: Role,
        parent: Frame?,
    ): Int =
        when (role) {
            Role.ROOT -> 0
            Role.KEY -> parent!!.newCol
            Role.VALUE, Role.ITEM -> parent!!.newCol + unit
        }

    private fun collectionColumn(
        i: Int,
        role: Role,
        parent: Frame?,
        dash: Int,
    ): Int {
        val mapping = scan.kind[i] == YamlEv.MAP
        return when (role) {
            Role.ROOT, Role.KEY -> {
                0
            }

            Role.VALUE -> {
                if (!mapping && scan.compactDashes) parent!!.newCol else parent!!.newCol + unit
            }

            Role.ITEM -> {
                if (lines.lineOf(scan.content[i]) == lines.lineOf(dash)) parent!!.newCol + 2 else parent!!.newCol + unit
            }
        }
    }

    /**
     * The index after the flow collection that starts with event [i] (its last event ends at the closing bracket);
     * scalars inside that span lines keep their trailing whitespace and blank lines.
     */
    private fun skipFlow(i: Int): Int {
        var depth = 0
        var j = i
        do {
            when (scan.kind[j]) {
                YamlEv.MAP, YamlEv.SEQ -> depth++
                YamlEv.END -> depth--
                YamlEv.SCALAR -> protectScalar(j)
            }
            j++
        } while (depth > 0)
        return j
    }

    private fun protectScalar(event: Int) {
        val from = lines.lineOf(scan.content[event])
        val to = lines.lineOf(scan.end[event] - 1)
        for (line in from until to) plan.keepEol[line] = true
    }

    /** A flow collection on one line gets normalized spacing; one over several lines moves with its first line. */
    private fun layoutFlow(
        first: Int,
        after: Int,
        end: Int,
    ) {
        val open = scan.content[first]
        val from = lines.lineOf(open)
        val to = lines.lineOf(end - 1)
        if (from == to) {
            val spaced = YamlFlowSpacing.rewrite(scan, first, after)
            plan.edits.add(open, end, spaced)
            return
        }
        val delta = if (plan.lead[from] >= 0) plan.lead[from] - lines.indent(from) else 0
        for (line in from + 1..to) shiftLine(line, delta, 0, false)
    }

    /** The dash that belongs to the item starting at [start]. */
    private fun dashBefore(start: Int): Int {
        val index = scan.dashes.lastBelow(start)
        return if (index >= 0) scan.dashes[index] else -1
    }

    /** Fixes the indentation of the line of [offset], when [offset] is the first thing on it. */
    private fun setLead(
        offset: Int,
        col: Int,
    ) {
        val line = lines.lineOf(offset)
        if (plan.lead[line] < 0 && lines.firstContent(line) == offset) plan.lead[line] = col
    }

    /** After a key ending at [keyEnd]: no gap before its colon, one space after it. */
    private fun keyColon(
        keyEnd: Int,
        alias: Boolean,
    ) {
        val index = scan.colons.firstAtLeast(keyEnd)
        if (index >= scan.colons.size) return
        val colon = scan.colons[index]
        if (!onlyBlanks(keyEnd, colon)) return
        // `*x:` would be read as the alias `x:`
        if (colon > keyEnd && !alias) plan.edits.add(keyEnd, colon, "")
        gapAfter(colon + 1)
    }

    private fun onlyBlanks(
        from: Int,
        to: Int,
    ): Boolean {
        for (p in from until to) if (text[p] != ' ') return false
        return true
    }

    /** One space at [from] when something other than a comment or the line's end follows on the line. */
    private fun gapAfter(from: Int) {
        var p = from
        while (p < text.length && text[p] == ' ') p++
        if (p == from || (p < text.length && text[p] == '#')) return
        if (p - from != 1) plan.edits.add(from, p, " ")
    }

    /** Single spaces between the anchor and tag starting at [from] and what follows them on their line. */
    private fun gapsInProperties(from: Int) {
        var p = from
        while (p < text.length && (text[p] == '&' || text[p] == '!')) {
            while (p < text.length && !text[p].isWhitespace()) p++
            gapAfter(p)
            while (p < text.length && text[p] == ' ') p++
        }
    }

    /** Lines no element decided keep their indentation, own-line comments follow their neighbours. */
    private fun finish() {
        val count = lines.count
        val comments = BooleanArray(count)
        for (line in 0 until count) {
            if (plan.lead[line] >= 0) continue
            val from = lines.firstContent(line)
            if (from < lines.end(line) &&
                text[from] == '#'
            ) {
                comments[line] = true
            } else {
                plan.lead[line] = lines.indent(line)
            }
        }
        val next = IntArray(count)
        var following = -1
        for (line in count - 1 downTo 0) {
            next[line] = following
            if (!comments[line] && !lines.isBlank(line)) following = line
        }
        var previous = -1
        val open = ArrayList<Level>()
        var opening = 0
        for (line in 0 until count) {
            if (comments[line]) {
                plan.lead[line] = commentLead(line, previous, next[line], open)
            } else if (!lines.isBlank(line)) {
                previous = line
                while (opening < levels.size && levels[opening].first <= line) open.add(levels[opening++])
                while (open.isNotEmpty() && open.last().last < line) open.removeLast()
            }
        }
    }

    /**
     * The indentation of the own-line comment [line] between the content lines [previous] and [next] (-1: none): the
     * next line's, except at the end of a block (the next line is shallower than the last one) when the comment is
     * deeper than the next line: it stays in the deepest block that was open at the last line and began no right of
     * the comment, at that block's new indentation.
     */
    private fun commentLead(
        line: Int,
        previous: Int,
        next: Int,
        open: List<Level>,
    ): Int {
        val depth = lines.indent(line)
        val nextDepth = if (next >= 0) lines.indent(next) else 0
        if (previous >= 0 && nextDepth < depth && nextDepth < lines.indent(previous)) {
            val level = open.lastOrNull { it.oldCol <= depth }
            if (level != null) return level.newCol
        }
        return if (next >= 0) plan.lead[next] else 0
    }

    private companion object {
        const val CANCEL_INTERVAL = 1024
    }
}
