package dev.sluide.resourcemonitor.ui

import dev.sluide.resourcemonitor.processes.ProcessRow
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Thoreau's pid: the snapshotter gives it as the parent of direct children and orphans. */
private const val SELF = 1L

private class Node(
    var row: ProcessRow,
) {
    val children = mutableListOf<Node>()
}

private class Nodes : ProcessTree<Node> {
    val top = mutableListOf<Node>()

    override fun create(row: ProcessRow) = Node(row)

    override fun update(
        node: Node,
        row: ProcessRow,
    ) {
        node.row = row
    }

    override fun children(parent: Node?) = parent?.children ?: top
}

private fun Node.pids(): List<Long> = children.map { it.row.pid }

class ProcessTreeModelTest {
    private val nodes = Nodes()
    private val model = ProcessTreeModel(nodes)

    @Test
    fun `direct children go to the top level and descendants under their parent`() {
        model.apply(
            listOf(
                processRow(10, SELF),
                processRow(11, 10),
                processRow(12, 11),
                processRow(13, 10),
                processRow(20, SELF),
            ),
        )

        assertEquals(listOf(10L, 20L), nodes.top.map { it.row.pid })
        val ten = nodes.top[0]
        assertEquals(listOf(11L, 13L), ten.pids())
        assertEquals(listOf(12L), ten.children[0].pids())
        assertTrue(nodes.top[1].children.isEmpty())
    }

    @Test
    fun `a process seen again keeps its node and gets its new row`() {
        model.apply(listOf(processRow(10, SELF), processRow(11, 10)))
        assertEquals(listOf(10L), nodes.top.map { it.row.pid })
        val ten = nodes.top.single()
        val eleven = ten.children.single()

        val updated = processRow(11, 10, label = "Terminal 1")
        model.apply(listOf(processRow(10, SELF), updated, processRow(12, 10)))

        assertSame(ten, nodes.top.single())
        assertSame(eleven, ten.children[0])
        assertEquals(updated, eleven.row)
        assertEquals(listOf(11L, 12L), ten.pids())
    }

    @Test
    fun `processes seen again keep their place, new ones come after them`() {
        model.apply(listOf(processRow(10, SELF), processRow(20, SELF)))

        model.apply(listOf(processRow(10, SELF), processRow(15, SELF), processRow(20, SELF)))

        assertEquals(listOf(10L, 20L, 15L), nodes.top.map { it.row.pid })
    }

    @Test
    fun `a process missing from one snapshot is listed again when it is back`() {
        model.apply(listOf(processRow(10, SELF)))
        model.apply(emptyList())

        model.apply(listOf(processRow(10, SELF)))

        assertEquals(listOf(10L), nodes.top.map { it.row.pid })
    }

    @Test
    fun `an ended process is removed`() {
        model.apply(listOf(processRow(10, SELF), processRow(11, 10), processRow(12, 10), processRow(20, SELF)))

        model.apply(listOf(processRow(10, SELF), processRow(12, 10)))

        assertEquals(listOf(10L), nodes.top.map { it.row.pid })
        assertEquals(listOf(12L), nodes.top.single().pids())
    }

    @Test
    fun `a reused pid with another start is a new process`() {
        model.apply(listOf(processRow(10, SELF)))
        assertEquals(listOf(10L), nodes.top.map { it.row.pid })
        val old = nodes.top.single()

        model.apply(listOf(processRow(10, SELF, start = Instant.parse("2026-11-30T11:00:00Z"))))

        assertNotSame(old, nodes.top.single())
        assertEquals(
            Instant.parse("2026-11-30T11:00:00Z"),
            nodes.top
                .single()
                .row.start,
        )
    }

    @Test
    fun `a process whose parent ended moves to the top level with its node`() {
        model.apply(listOf(processRow(10, SELF), processRow(11, 10), processRow(12, 11)))
        assertEquals(listOf(10L), nodes.top.map { it.row.pid })
        val eleven =
            nodes.top
                .single()
                .children
                .single()

        model.apply(listOf(processRow(11, SELF), processRow(12, 11)))

        assertEquals(listOf(eleven), nodes.top)
        assertEquals(listOf(12L), eleven.pids())
    }

    @Test
    fun `a process listed under another parent moves there`() {
        model.apply(listOf(processRow(10, SELF), processRow(20, SELF), processRow(21, 20)))
        assertEquals(listOf(10L, 20L), nodes.top.map { it.row.pid })
        val moved = nodes.top[1].children.single()

        model.apply(listOf(processRow(10, SELF), processRow(20, SELF), processRow(21, 10)))

        assertEquals(listOf(moved), nodes.top[0].children)
        assertTrue(nodes.top[1].children.isEmpty())

        model.apply(listOf(processRow(10, SELF), processRow(20, SELF), processRow(21, 10)))

        assertEquals(listOf(moved), nodes.top[0].children, "moved once")
    }

    @Test
    fun `the descendant count covers children and their children`() {
        model.apply(listOf(processRow(10, SELF), processRow(11, 10), processRow(12, 11), processRow(13, 10)))

        assertEquals(3, model.descendantCount(processRow(10, SELF)))
        assertEquals(1, model.descendantCount(processRow(11, 10)))
        assertEquals(0, model.descendantCount(processRow(12, 11)))
        assertEquals(0, model.descendantCount(processRow(99, SELF)))
    }
}
