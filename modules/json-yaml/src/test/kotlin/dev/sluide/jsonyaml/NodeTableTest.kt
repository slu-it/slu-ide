package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class NodeTableTest {
    @ParameterizedTest(name = "at most {0} is position {1}")
    @CsvSource("0,-1", "1,-1", "2,0", "3,0", "4,1", "5,1", "6,2", "7,2", "100,2")
    fun `finds the last position at most a value`(
        value: Int,
        expected: Int,
    ) {
        val list = IntList()
        for (n in listOf(2, 4, 6)) list.add(n)
        assertEquals(expected, list.lastAtMost(value))
    }

    @Test
    fun `refuses to read a position that was never added`() {
        val list = IntList()
        list.add(5)
        assertEquals(5, list[0])
        assertEquals("position 1 of 1", assertThrows<IllegalArgumentException> { list[1] }.message)
        assertEquals("position 0 of 0", assertThrows<IllegalArgumentException> { IntList()[0] }.message)
    }

    @Test
    fun `an empty list has no position`() {
        assertEquals(-1, IntList().lastAtMost(5))
    }

    @Test
    fun `keeps every int when it grows`() {
        val list = IntList()
        for (n in 0 until 100) list.add(n * 2)
        assertEquals(100, list.size)
        assertEquals(198, list[99])
        assertEquals(49, list.lastAtMost(99))
        list[3] = 7
        assertEquals(7, list[3])
    }

    @Test
    fun `stores the parts of a node and closes its subtree`() {
        val table = NodeTable()
        val root = table.add(10, -1, -1, -1)
        val member = table.add(12, root, 15, -1)
        val item = table.add(20, member, -1, 3)
        table.close(item, 22)
        table.close(member, 23)
        val other = table.add(30, root, 33, -1)
        table.close(other, 35)
        table.close(root, 40)
        assertEquals(4, table.size)
        assertEquals(listOf(10, 12, 20, 30), (0 until 4).map { table.start(it) })
        assertEquals(listOf(40, 23, 22, 35), (0 until 4).map { table.end(it) })
        assertEquals(listOf(-1, root, member, root), (0 until 4).map { table.parent(it) })
        assertEquals(listOf(-1, 15, -1, 33), (0 until 4).map { table.keyEnd(it) })
        assertEquals(listOf(-1, -1, 3, -1), (0 until 4).map { table.index(it) })
        assertEquals(listOf(4, 3, 3, 4), (0 until 4).map { table.subtreeEnd(it) })
        assertEquals(
            listOf(-1, 0, 0, 1, 2, 2, 3, 3),
            listOf(9, 10, 11, 12, 20, 29, 30, 99).map {
                table.lastStartingAtOrBefore(it)
            },
        )
    }

    @Test
    fun `a key that ends at offset 0 is still a key`() {
        val table = NodeTable()
        val node = table.add(0, -1, 0, -1)
        assertTrue(table.hasKey(node))
        assertFalse(table.hasKey(table.add(1, -1, -1, -1)))
    }

    @Test
    fun `finds the document of a caret`() {
        val docs = Documents()
        assertEquals(-1, docs.nearest(3))
        docs.add(5, 0)
        docs.add(20, 4)
        docs.setRoot(1, 9)
        assertEquals(2, docs.size)
        assertEquals(listOf(0, 0, 0, 1, 1), listOf(0, 5, 19, 20, 99).map { docs.nearest(it) })
        assertEquals(-1, docs.root(0))
        assertEquals(9, docs.root(1))
        assertEquals(4, docs.line(1))
    }

    @Test
    fun `a key that is not a string matches no name`() {
        val table = NodeTable()
        val root = table.add(0, -1, -1, -1)
        val member = table.add(1, root, 2, -1)
        table.close(member, 5)
        table.close(root, 6)
        val docs = Documents()
        docs.add(0, 0)
        docs.setRoot(0, root)
        val index = KeyPathIndex(table, docs) { PathSegment.Key("?", isString = false) }
        assertEquals(KeyPathFind.NotFound("Not found: .\"?\""), index.find(".\"?\"", 0))
        assertEquals(listOf<PathSegment>(PathSegment.Key("?", isString = false)), index.at(3)?.segments)
    }
}
