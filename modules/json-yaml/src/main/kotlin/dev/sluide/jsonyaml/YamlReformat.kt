package dev.sluide.jsonyaml

/** The changes to the gaps inside lines: `[start, end)` of the text becomes `text`; kept in text order. */
internal class YamlEdits {
    private var starts = YamlInts()
    private var ends = YamlInts()
    private var texts = ArrayList<String>()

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

    /** Puts the edits in text order (they are added in event order, which is nearly that). */
    fun sort() {
        var sorted = true
        for (i in 1 until size) if (starts[i] < starts[i - 1]) sorted = false
        if (sorted) return
        val order = (0 until size).sortedBy { starts[it] }
        val newStarts = YamlInts()
        val newEnds = YamlInts()
        val newTexts = ArrayList<String>()
        for (i in order) {
            newStarts.add(starts[i])
            newEnds.add(ends[i])
            newTexts.add(texts[i])
        }
        starts = newStarts
        ends = newEnds
        texts = newTexts
    }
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
) {
    private val text = scan.text
    private val lines = scan.lines
    val plan = YamlLinePlan(lines)

    /** An open block collection: [newCol] is where its keys or dashes go, [oldCol] where they were. */
    private class Frame(
        val mapping: Boolean,
        val newCol: Int,
        val oldCol: Int,
    ) {
        var expectKey = true
    }

    private enum class Role { ROOT, KEY, VALUE, ITEM }

    private val frames = ArrayList<Frame>()

    fun run(): YamlLinePlan {
        var i = 0
        while (i < scan.kind.size) i = step(i)
        finish()
        plan.edits.sort()
        return plan
    }

    private fun step(i: Int): Int {
        when (scan.kind[i]) {
            YamlEv.DOC_START -> {
                frames.clear()
                if (scan.flags[i] and YamlEv.EXPLICIT != 0) gapAfter(scan.end[i])
            }

            YamlEv.END -> {
                frames.removeLastOrNull()
            }

            YamlEv.DOC_END -> {}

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
        if (scan.kind[i] == YamlEv.SCALAR && scan.end[i] > content) markScalar(i, parent)
        var next = i + 1
        var nodeEnd = scan.end[i]
        if (block) {
            frames.add(Frame(scan.kind[i] == YamlEv.MAP, col, lines.column(content)))
        } else if (scan.kind[i] == YamlEv.MAP || scan.kind[i] == YamlEv.SEQ) {
            val skipped = skipFlow(i)
            next = skipped.first
            nodeEnd = skipped.second
            layoutFlow(i, next, nodeEnd)
        }
        if (role == Role.KEY) keyColon(start, nodeEnd)
        return next
    }

    /** The offset of the `?` that starts the entry whose key is event [i], or -1 for a key without one. */
    private fun explicitQuestion(i: Int): Int {
        val index = scan.questions.lastBelow(scan.start[i])
        if (index < 0) return -1
        val question = scan.questions[index]
        var p = question + 1
        while (p < scan.start[i]) {
            when {
                text[p] == '#' && text[p - 1].isWhitespace() -> while (p < scan.start[i] && text[p] != '\n') p++
                text[p].isWhitespace() -> p++
                else -> return -1
            }
        }
        return question
    }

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
        setLead(question, frame.newCol)
        var end = question + 1
        var next = keyEvent
        repeat(2) {
            var depth = 0
            do {
                when (scan.kind[next]) {
                    YamlEv.MAP, YamlEv.SEQ -> depth++
                    YamlEv.END -> depth--
                }
                if (scan.kind[next] == YamlEv.SCALAR) {
                    protectScalar(next)
                    if (scan.flags[next] and YamlEv.BLOCK_SCALAR != 0 && scan.end[next] > scan.content[next]) {
                        val from = lines.lineOf(scan.content[next])
                        for (line in from + 1..lines.lineOf(scan.end[next] - 1)) shiftLine(line, delta, 0, true)
                    }
                }
                val leaf = scan.kind[next] != YamlEv.MAP && scan.kind[next] != YamlEv.SEQ
                if (leaf && (scan.kind[next] != YamlEv.END || scan.flags[next] and YamlEv.FLOW != 0)) {
                    end = maxOf(end, scan.end[next])
                }
                next++
            } while (depth > 0)
        }
        frame.expectKey = true
        val first = lines.lineOf(question)
        for (line in first + 1..lines.lineOf(end - 1)) {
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
        } else if (to > from) {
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
     * The index after the flow collection that starts with event [i], and the end offset of its closing bracket;
     * scalars inside that span lines keep their trailing whitespace and blank lines.
     */
    private fun skipFlow(i: Int): Pair<Int, Int> {
        var depth = 0
        var j = i
        var end: Int
        do {
            when (scan.kind[j]) {
                YamlEv.MAP, YamlEv.SEQ -> depth++
                YamlEv.END -> depth--
                YamlEv.SCALAR -> protectScalar(j)
            }
            end = scan.end[j]
            j++
        } while (depth > 0)
        return j to end
    }

    private fun protectScalar(event: Int) {
        if (scan.end[event] <= scan.content[event]) return
        val from = lines.lineOf(scan.content[event])
        val to = lines.lineOf(scan.end[event] - 1)
        for (line in from until to) plan.keepEol[line] = true
        for (line in from + 1..to) plan.keepBlank[line] = true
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
            if (text.regionMatches(open, spaced, 0, spaced.length) && spaced.length == end - open) return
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
        keyStart: Int,
        keyEnd: Int,
    ) {
        val index = scan.colons.firstAtLeast(keyEnd)
        if (index >= scan.colons.size) return
        val colon = scan.colons[index]
        if (keyEnd > keyStart && colon > keyEnd && onlyBlanks(keyEnd, colon)) plan.edits.add(keyEnd, colon, "")
        gapAfter(colon + 1)
    }

    private fun onlyBlanks(
        from: Int,
        to: Int,
    ): Boolean {
        for (p in from until to) if (text[p] != ' ' && text[p] != '\t') return false
        return true
    }

    /** One space at [from] when something other than a comment or the line's end follows on the line. */
    private fun gapAfter(from: Int) {
        var p = from
        while (p < text.length && (text[p] == ' ' || text[p] == '\t')) p++
        if (p == from || p >= text.length || text[p] == '\n' || text[p] == '\r' || text[p] == '#') return
        if (p - from != 1 || text[from] != ' ') plan.edits.add(from, p, " ")
    }

    /** Single spaces between the anchor and tag starting at [from] and what follows them on their line. */
    private fun gapsInProperties(from: Int) {
        var p = from
        while (p < text.length && (text[p] == '&' || text[p] == '!')) {
            while (p < text.length && !text[p].isWhitespace()) p++
            gapAfter(p)
            while (p < text.length && (text[p] == ' ' || text[p] == '\t')) p++
        }
    }

    /** Lines no element decided keep their indentation, own-line comments follow their neighbours. */
    private fun finish() {
        val count = lines.count
        val comments = BooleanArray(count)
        for (line in 0 until count) {
            if (plan.lead[line] >= 0 || lines.isBlank(line)) continue
            if (text[lines.firstContent(line)] == '#') comments[line] = true else plan.lead[line] = lines.indent(line)
        }
        val next = IntArray(count)
        var following = -1
        for (line in count - 1 downTo 0) {
            next[line] = following
            if (!comments[line] && !lines.isBlank(line)) following = line
        }
        var previous = -1
        for (line in 0 until count) {
            if (comments[line]) {
                plan.lead[line] = commentLead(line, previous, next[line])
            } else if (!lines.isBlank(line)) {
                previous = line
            }
        }
    }

    /**
     * The indentation of the own-line comment [line] between the content lines [previous] and [next] (-1: none): the
     * next line's, except at the end of a block, where the comment is no deeper than the block's last line.
     */
    private fun commentLead(
        line: Int,
        previous: Int,
        next: Int,
    ): Int {
        val depth = lines.indent(line)
        val nextDepth = if (next >= 0) lines.indent(next) else 0
        if (nextDepth < depth && previous >= 0 && depth >= lines.indent(previous)) return plan.lead[previous]
        return if (next >= 0) plan.lead[next] else 0
    }
}
