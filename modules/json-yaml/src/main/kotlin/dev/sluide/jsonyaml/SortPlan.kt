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

/** The plan is inconsistent (overlapping spans): a bug, not the user's text. The transform refuses. */
internal class SortAbort : RuntimeException(null, null, false, false)

/** Builds and writes the pieces of a Sort Keys result. */
internal object SortPlan {
    private const val CANCEL_INTERVAL = 1024

    /** The span `[from, to)` with the [nested] groups (in text order, inside the span) and the text between them. */
    fun region(
        from: Int,
        to: Int,
        nested: List<SortGroup>,
    ): SortGroup {
        val parts = ArrayList<SortPart>(nested.size * 2 + 1)
        var pos = from
        for (group in nested) {
            if (group.start < pos || group.end > to) throw SortAbort()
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
     * Writes [root] into [out] (iterative: groups nest as deep as the text) and sets every group's `outStart`. False
     * once [cancelled] says true; it is asked every 1024 pieces.
     */
    fun write(
        root: SortGroup,
        text: String,
        out: FormatBuilder,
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
