package dev.sluide.resourcemonitor.ui

import dev.sluide.resourcemonitor.processes.ProcessKey
import dev.sluide.resourcemonitor.processes.ProcessRow

/** The nodes of a tree of process rows, e.g. the `TreeItem`s of a `TreeTableView`; tests use plain nodes. */
internal interface ProcessTree<N> {
    fun create(row: ProcessRow): N

    fun update(
        node: N,
        row: ProcessRow,
    )

    /** The children of [parent], or the top level when it is `null`; the model changes this list in place. */
    fun children(parent: N?): MutableList<N>
}

/**
 * Keeps [tree] in step with the snapshots of the child processes. A process is identified by its pid and start: its
 * node stays the same object from one snapshot to the next and only gets its new row, so the selection and expansion
 * of a view survive. Ended processes are removed, new ones added under their parent, or at the top level when the
 * parent is not in the snapshot.
 */
internal class ProcessTreeModel<N : Any>(
    private val tree: ProcessTree<N>,
) {
    /** A node and the entry of its parent, `null` at the top level; a removed parent's entry stays reachable. */
    private class Entry<N>(
        val key: ProcessKey,
        val node: N,
        var parent: Entry<N>?,
    )

    private val entries = HashMap<ProcessKey, Entry<N>>()

    /** Applies [rows], a snapshot that lists parents before their children. */
    fun apply(rows: List<ProcessRow>) {
        val keys = rows.mapTo(HashSet(), ::keyOf)
        for (ended in entries.values.filter { it.key !in keys }) {
            childrenOf(ended.parent).remove(ended.node)
            entries.remove(ended.key)
        }
        // A snapshot lists each running pid once, and a parent before its children.
        val byPid = HashMap<Long, Entry<N>>()
        for (row in rows) {
            val parent = row.parentPid?.let(byPid::get)
            val key = keyOf(row)
            val entry = entries[key]
            if (entry == null) {
                val created = Entry(key, tree.create(row), parent)
                childrenOf(parent).add(created.node)
                entries[key] = created
                byPid[row.pid] = created
            } else {
                tree.update(entry.node, row)
                if (entry.parent !== parent) {
                    childrenOf(entry.parent).remove(entry.node)
                    childrenOf(parent).add(entry.node)
                    entry.parent = parent
                }
                byPid[row.pid] = entry
            }
        }
    }

    /** How many descendants the node of [row] has in the tree; 0 when it is not in the tree. */
    fun descendantCount(row: ProcessRow): Int {
        val entry = entries[keyOf(row)] ?: return 0
        return countBelow(entry.node)
    }

    private fun countBelow(node: N): Int = tree.children(node).sumOf { 1 + countBelow(it) }

    private fun childrenOf(parent: Entry<N>?): MutableList<N> = tree.children(parent?.node)

    private fun keyOf(row: ProcessRow) = ProcessKey(row.pid, row.start)
}
