package dev.sluide.jsonyaml

/** A piece of a Sort Keys result: text copied from the input, a literal, or a group of pieces over a span of it. */
internal sealed interface SortPart

/** `text[from, to)` of the input. */
internal class SortCopy(
    val from: Int,
    val to: Int,
) : SortPart

internal class SortLiteral(
    val text: String,
) : SortPart

/** The pieces that make up the input span `[start, end)`; [outStart] is where the writer began them in the result. */
internal class SortGroup(
    val start: Int,
    val end: Int,
    val parts: List<SortPart>,
) : SortPart {
    var outStart = -1
}

/** Builds and writes the pieces of a Sort Keys result. */
internal object SortPlan {
    private const val CANCEL_INTERVAL = 1024

    /**
     * The span `[from, to)` with the [nested] groups (in text order, inside the span, which the walks guarantee) and
     * the text between them.
     */
    fun region(
        from: Int,
        to: Int,
        nested: List<SortGroup>,
    ): SortGroup {
        val parts = ArrayList<SortPart>()
        var pos = from
        for (group in nested) {
            check(group.start >= pos && group.end <= to) { "The nested groups overlap or leave their span" }
            if (group.start > pos) parts.add(SortCopy(pos, group.start))
            parts.add(group)
            pos = group.end
        }
        if (pos < to) parts.add(SortCopy(pos, to))
        return SortGroup(from, to, parts)
    }

    /** Adds `text[from, to)` without the character at [skip] (a comma that is rebuilt), when that lies inside. */
    fun copyWithout(
        from: Int,
        to: Int,
        skip: Int,
        into: MutableList<SortPart>,
    ) {
        if (skip in from until to) {
            if (skip > from) into.add(SortCopy(from, skip))
            if (skip + 1 < to) into.add(SortCopy(skip + 1, to))
        } else if (to > from) {
            into.add(SortCopy(from, to))
        }
    }

    /**
     * Writes [root] into [out] (iterative: groups nest as deep as the text) and sets every group's `outStart`; it
     * also notes in [tracker] where the input character at its caret was copied to. False once [cancelled] says
     * true; it is asked every 1024 pieces.
     */
    fun write(
        root: SortGroup,
        text: String,
        out: FormatBuilder,
        tracker: CaretTracker? = null,
        cancelled: () -> Boolean,
    ): Boolean {
        val groups = ArrayList<SortGroup>()
        var indexes = IntArray(16)
        root.outStart = out.length
        groups.add(root)
        var pieces = 0
        while (groups.isNotEmpty()) {
            val depth = groups.size - 1
            val top = groups[depth]
            val i = indexes[depth]
            if (i == top.parts.size) {
                groups.removeAt(depth)
                continue
            }
            indexes[depth] = i + 1
            if (++pieces % CANCEL_INTERVAL == 0 && cancelled()) return false
            when (val part = top.parts[i]) {
                is SortCopy -> {
                    if (tracker != null && tracker.caret >= part.from && tracker.caret < part.to) {
                        tracker.written = out.length + tracker.caret - part.from
                    }
                    out.append(text, part.from, part.to)
                }

                is SortLiteral -> {
                    out.append(part.text)
                }

                is SortGroup -> {
                    part.outStart = out.length
                    if (groups.size + 1 > indexes.size) indexes = indexes.copyOf(indexes.size * 2)
                    indexes[groups.size] = 0
                    groups.add(part)
                }
            }
        }
        return true
    }
}
