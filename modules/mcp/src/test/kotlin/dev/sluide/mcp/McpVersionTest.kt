package dev.sluide.mcp

import tools.jackson.databind.JsonNode
import kotlin.test.Test
import kotlin.test.assertEquals

class McpVersionTest {
    @Test
    fun `the version is the Implementation-Version of the class's jar, else dev`() {
        // Jackson's jar names its version in its manifest; this module's tests run from class folders, which have none.
        val jackson = requireNotNull(JsonNode::class.java.`package`.implementationVersion)

        assertEquals(jackson, versionOf(JsonNode::class.java))
        assertEquals("dev", versionOf(McpServer::class.java))
    }
}
