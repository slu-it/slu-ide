package dev.sluide.mcp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class McpPortsTest {
    @Test
    fun `the default range starts at 28700 and ends with 28799`() {
        assertEquals(28700, McpPorts.pick(taken = emptySet()) { true })
        assertEquals(28799, McpPorts.pick(taken = emptySet()) { it == 28799 })
        assertNull(McpPorts.pick(taken = emptySet()) { it < 28700 || it > 28799 })
    }

    @Test
    fun `skips the taken and the unbindable ports`() {
        assertEquals(13, McpPorts.pick(10..20, setOf(10, 11)) { it != 12 })
    }

    @Test
    fun `a taken port is not even tried`() {
        val tried = mutableListOf<Int>()

        McpPorts.pick(10..20, setOf(10)) { tried.add(it) }

        assertEquals(listOf(11), tried)
    }

    @Test
    fun `no free port gives none`() {
        assertNull(McpPorts.pick(10..11, setOf(10)) { false })
    }
}
