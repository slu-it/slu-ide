package dev.sluide.jsonyaml

/** The lines `[first, last]` a selection widens to; [keepIndent] when the first line keeps its indentation. */
internal class YamlScopeLines(
    val first: Int,
    val last: Int,
    val keepIndent: Boolean,
)

/** Finds the lines of the smallest node that covers a selection, within the document that holds it. */
internal object YamlScope {
    /** The lines to format for [selection], or null for the whole text. */
    fun find(
        scan: YamlScan,
        selection: FormatScope,
    ): YamlScopeLines? {
        val lines = scan.lines
        val docs = YamlInts()
        val docEvents = YamlInts()
        for (k in 0 until scan.kind.size) {
            if (scan.kind[k] == YamlEv.DOC_START) {
                docs.add(if (docs.size == 0) 0 else scan.start[k])
                docEvents.add(k)
            }
        }
        val doc = docs.lastBelow(selection.start + 1)
        val docEnd = if (doc + 1 < docs.size) docs[doc + 1] else scan.text.length
        if (selection.end > docEnd) return null
        val documentLines = {
            val first = lines.lineOf(docs[doc])
            val last = if (doc + 1 < docs.size) lines.lineOf(docs[doc + 1]) - 1 else lines.count - 1
            YamlScopeLines(first, last, false)
        }
        val node = smallestNode(scan, docEvents[doc], selection) ?: return documentLines()
        return YamlScopeLines(lines.lineOf(node.start), lines.lineOf(maxOf(node.end - 1, node.start)), true)
    }

    /** The start and end of the smallest non-root node of the document starting at event [first] covering [selection]. */
    private fun smallestNode(
        scan: YamlScan,
        first: Int,
        selection: FormatScope,
    ): Span? {
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        var best: Span? = null

        fun leave(
            start: Int,
            end: Int,
        ) {
            if (starts.isEmpty()) return
            ends[ends.size - 1] = maxOf(ends.last(), end)
            best = better(best, start, end, selection)
        }
        var k = first + 1
        while (k < scan.kind.size && scan.kind[k] != YamlEv.DOC_START) {
            when (scan.kind[k]) {
                YamlEv.SCALAR, YamlEv.ALIAS -> {
                    leave(scan.start[k], scan.end[k])
                }

                YamlEv.MAP, YamlEv.SEQ -> {
                    starts.add(scan.start[k])
                    ends.add(scan.end[k])
                }

                YamlEv.END -> {
                    val start = starts.removeLast()
                    val end = ends.removeLast()
                    leave(start, if (scan.flags[k] and YamlEv.FLOW != 0) scan.end[k] else end)
                }
            }
            k++
        }
        return best
    }

    private fun better(
        best: Span?,
        start: Int,
        end: Int,
        selection: FormatScope,
    ): Span? {
        // the nodes that cover a selection nest, and a node is left after the ones inside it: the first is the smallest
        if (best != null || start > selection.start || end < selection.end) return best
        return Span(start, end)
    }

    /** The source range of a node. */
    private class Span(
        val start: Int,
        val end: Int,
    )
}
