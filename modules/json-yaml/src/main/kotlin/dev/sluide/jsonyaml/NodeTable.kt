package dev.sluide.jsonyaml

/** A growing list of ints; [IntArray] underneath, so a million entries cost four megabytes. */
internal class IntList {
    private var items = IntArray(16)
    var size = 0
        private set

    fun add(value: Int) {
        if (size == items.size) items = items.copyOf(size * 2)
        items[size++] = value
    }

    operator fun get(position: Int): Int {
        require(position < size) { "position $position of $size" }
        return items[position]
    }

    operator fun set(
        position: Int,
        value: Int,
    ) {
        items[position] = value
    }

    /** The last position whose value is at most [value] in this ascending list, or -1. */
    fun lastAtMost(value: Int): Int {
        var low = 0
        var high = size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (items[mid] <= value) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }
}

/**
 * Every node of the texts of an index in pre-order, so the starts ascend and a node's subtree is the run of nodes up to
 * [subtreeEnd]. A builder (JSON, YAML) fills it with [add] in text order and finishes each node with [close].
 *
 * A node's range is where its text begins ([start]: the key for a member, the `-` for a YAML block sequence item, else
 * the value) to [end]. [keyEnd] is -1 for a root or an array item; [index] is -1 for a root or a member.
 */
internal class NodeTable {
    private val starts = IntList()
    private val ends = IntList()
    private val parents = IntList()
    private val keyEnds = IntList()
    private val indexes = IntList()
    private val subtreeEnds = IntList()

    val size get() = starts.size

    /** Adds a node, still open; returns its number. */
    fun add(
        start: Int,
        parent: Int,
        keyEnd: Int,
        index: Int,
    ): Int {
        starts.add(start)
        ends.add(start)
        parents.add(parent)
        keyEnds.add(keyEnd)
        indexes.add(index)
        subtreeEnds.add(0)
        return size - 1
    }

    /** Ends [node] at [end]; every node added after it is inside it. */
    fun close(
        node: Int,
        end: Int,
    ) {
        ends[node] = end
        subtreeEnds[node] = size
    }

    fun start(node: Int) = starts[node]

    fun end(node: Int) = ends[node]

    fun parent(node: Int) = parents[node]

    fun keyEnd(node: Int) = keyEnds[node]

    fun hasKey(node: Int) = keyEnds[node] >= 0

    fun index(node: Int) = indexes[node]

    /** The number after the last node of [node]'s subtree. */
    fun subtreeEnd(node: Int) = subtreeEnds[node]

    /** The last node starting at or before [offset], or -1. */
    fun lastStartingAtOrBefore(offset: Int) = starts.lastAtMost(offset)
}

/** The documents of an index in text order: where each begins, its line, and its root node or -1. */
internal class Documents {
    private val froms = IntList()
    private val lines = IntList()
    private val roots = IntList()

    val size get() = froms.size

    fun add(
        from: Int,
        line: Int,
    ) {
        froms.add(from)
        lines.add(line)
        roots.add(-1)
    }

    fun setRoot(
        document: Int,
        node: Int,
    ) {
        roots[document] = node
    }

    fun root(document: Int) = roots[document]

    fun line(document: Int) = lines[document]

    /** The document that holds [offset] or the nearest one before it; the first one before all; -1 without documents. */
    fun nearest(offset: Int) = if (size == 0) -1 else froms.lastAtMost(offset).coerceAtLeast(0)
}
