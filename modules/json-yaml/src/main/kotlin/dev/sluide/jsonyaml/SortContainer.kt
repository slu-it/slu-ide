package dev.sluide.jsonyaml

/**
 * One member of an object or mapping: its [key] (decoded), [rank] (0 for a YAML merge key, which stays first in its own
 * order, else 1), where its key starts ([keyStart]) and its value ends ([valueEnd]), and the sorted groups inside it.
 * [start] and [end] are the member's slice once its gaps are resolved: from its attached comments to its trailing
 * comment; [commaAt] is the comma after it, wherever it sits.
 */
internal class SortMember(
    val key: String,
    val rank: Int,
    val keyStart: Int,
    val valueEnd: Int,
    val nested: MutableList<SortGroup>,
) {
    var start = keyStart
    var end = valueEnd
    var commaAt = -1

    /** Whether the slice ends with a line comment, so that no text may follow on its line. */
    var endsWithLine = false

    /** The group that writes this member (its head, with commas), set when the container is planned. */
    var placed: SortGroup? = null

    /** Whether a comma was written after this member in the result. */
    var newComma = false

    /** Whether its container has commas between the members (JSON, flow mapping), not lines. */
    var commaMode = false
}

/** Finds the innermost member of a re-ordered container that holds the caret. */
internal class CaretTracker(
    val caret: Int,
) {
    var member: SortMember? = null
        private set

    /** Where the writer put the input character at [caret] in the result (-1: not written, or not asked). */
    var written = -1

    fun offer(members: List<SortMember>) {
        if (member == null) member = members.firstOrNull { caret >= it.start && caret <= it.end }
    }
}

/** The order of the members of one container and the pieces of its re-ordered text. */
internal object ContainerPlan {
    private val byKey =
        Comparator<SortMember> { a, b ->
            when {
                a.rank != b.rank -> a.rank.compareTo(b.rank)
                else -> KeyOrder.compare(a.key, b.key)
            }
        }

    /** The members' indexes in their new order, or null when they already are in order. */
    fun order(members: List<SortMember>): IntArray? {
        var sorted = true
        for (i in 1 until members.size) {
            if (byKey.compare(members[i - 1], members[i]) > 0) {
                sorted = false
                break
            }
        }
        if (sorted) return null
        return members.indices.sortedWith { a, b -> byKey.compare(members[a], members[b]) }.toIntArray()
    }

    /**
     * The groups inside the members, for a container that stays as it is. Reuses the first non-empty list (the members
     * are not used again), so that a chain of containers passes its groups up without copying them.
     */
    fun flatten(members: List<SortMember>): MutableList<SortGroup> {
        var result: MutableList<SortGroup>? = null
        for (member in members) {
            val list = result
            if (list == null) result = member.nested else list.addAll(member.nested)
        }
        return result ?: ArrayList()
    }

    /**
     * Fills each member's [SortMember.start], [SortMember.end] and [SortMember.commaAt]. [tokenize] lists the comments
     * and commas in a range. [openEnd] is the end of the opening bracket, or -1 for a block mapping, whose first member
     * starts at [firstStart]; [closeStart] ends the last gap (the closing bracket, or the end of the last line).
     */
    fun resolve(
        text: String,
        members: List<SortMember>,
        tokenize: (from: Int, to: Int, into: GapTokens) -> Unit,
        openEnd: Int,
        closeStart: Int,
        firstStart: Int,
    ) {
        val tokens = GapTokens()
        val gap = GapResolution()
        if (openEnd >= 0) {
            val first = members[0].keyStart
            tokenize(openEnd, first, tokens)
            SortGaps.resolve(text, tokens, openEnd, first, openEnd, hasPrev = false, hasNext = true, out = gap)
            members[0].start = gap.attachStart
        } else {
            members[0].start = firstStart
        }
        for (i in members.indices) {
            val member = members[i]
            val hasNext = i < members.size - 1
            val nextStart = if (hasNext) members[i + 1].keyStart else closeStart
            tokenize(member.valueEnd, nextStart, tokens)
            SortGaps.resolve(text, tokens, member.valueEnd, nextStart, -1, hasPrev = true, hasNext = hasNext, out = gap)
            member.end = gap.trailingEnd
            member.commaAt = gap.commaAt
            member.endsWithLine = gap.trailingLine
            if (hasNext) members[i + 1].start = gap.attachStart
        }
    }

    /** A block mapping: whole slices in their new [order], the text between the slots where it was. */
    fun planBlock(
        members: List<SortMember>,
        order: IntArray,
        tracker: CaretTracker,
    ): SortGroup {
        val groups = members.map { SortPlan.region(it.start, it.end, it.nested) }
        members.forEachIndexed { i, member -> member.placed = groups[i] }
        val parts = ArrayList<SortPart>()
        for (slot in members.indices) {
            parts.add(groups[order[slot]])
            if (slot < members.size - 1) {
                SortPlan.copyWithout(members[slot].end, members[slot + 1].start, -1, parts)
            }
        }
        tracker.offer(members)
        return SortGroup(members[0].start, members.last().end, parts)
    }

    /**
     * A JSON object or flow mapping between [prefixStart] and [suffixEnd]: the members in their new [order], the commas
     * rebuilt after each but the last (and after the last when the input had a trailing comma), the text between the
     * slots where it was.
     */
    fun planCommas(
        text: String,
        members: List<SortMember>,
        order: IntArray,
        prefixStart: Int,
        suffixEnd: Int,
        tracker: CaretTracker,
    ): SortGroup {
        val last = members.size - 1
        val trailing = members[last].commaAt >= 0
        val parts = ArrayList<SortPart>()
        SortPlan.copyWithout(prefixStart, members[0].start, -1, parts)
        for (slot in members.indices) {
            val member = members[order[slot]]
            val head = SortPlan.region(member.start, member.valueEnd, member.nested)
            member.placed = head
            member.commaMode = true
            parts.add(head)
            member.newComma = slot < last || trailing
            if (member.newComma) parts.add(SortLiteral(","))
            SortPlan.copyWithout(member.valueEnd, member.end, member.commaAt, parts)
            val following = members[slot]
            val followingEnd = if (slot < last) members[slot + 1].start else suffixEnd
            if (member.endsWithLine && !startsWithBreak(text, following.end, followingEnd)) {
                parts.add(SortLiteral("\n"))
            }
            if (slot < last) SortPlan.copyWithout(following.end, followingEnd, following.commaAt, parts)
        }
        SortPlan.copyWithout(members[last].end, suffixEnd, members[last].commaAt, parts)
        tracker.offer(members)
        return SortGroup(prefixStart, suffixEnd, parts)
    }

    /**
     * Whether `text[from, to)` starts with a line break. A comma that stays in a gap always follows one (a comma on its
     * member's line is part of the member's slice), so it never stands first.
     */
    private fun startsWithBreak(
        text: String,
        from: Int,
        to: Int,
    ) = from < to && (text[from] == '\n' || text[from] == '\r')

    /**
     * The caret anchor, counted in [built] as `FormatFinish` asks: for the member of [tracker] that was written in the
     * result, the characters before its new start and the offset inside it; else the place where the writer copied
     * the text the caret stands in (a comment or blank lines that stay by position); else (the end of the region) the
     * significant characters before the caret in `text[from, caret)`, which are as many in the result.
     */
    fun anchor(
        tracker: CaretTracker,
        built: String,
        text: String,
        from: Int,
        caret: Int,
    ): CaretAnchor {
        val member = tracker.member
        val placed = member?.placed
        if (member == null || placed == null || placed.outStart < 0) {
            val at = tracker.written
            if (at < 0) return CaretAnchor(FormatCaret.nonWhitespace(text, from, caret))
            val before = FormatCaret.nonWhitespace(built, 0, at)
            return CaretAnchor(before, at - FormatCaret.offsetOfNth(built, before))
        }
        val inside =
            when {
                !member.commaMode || caret <= member.valueEnd -> {
                    caret - member.start
                }

                else -> {
                    val commaBefore = if (member.commaAt in member.valueEnd until caret) 1 else 0
                    (member.valueEnd - member.start) + (if (member.newComma) 1 else 0) +
                        (caret - member.valueEnd) - commaBefore
                }
            }
        return CaretAnchor(FormatCaret.nonWhitespace(built, 0, placed.outStart), inside)
    }
}
