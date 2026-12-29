package dev.sluide.mcp.tools

import dev.sluide.mcp.McpHttp
import dev.sluide.mcp.McpServer
import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.McpTokens
import dev.sluide.mcp.json
import dev.sluide.mcp.requestBody
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThoreauMcpToolsTest {
    @TempDir
    lateinit var project: Path

    private val tokens = McpTokens()
    private val session = McpSessionId("session")
    private val actions = FakeMcpActions()

    private fun tools() = listOf(OpenFileTool({ project }, actions), CreateScratchTool(actions), NotifyTool(actions))

    @Test
    fun `the instructions are within the server's limit and name the tools`() {
        McpServer(0, tokens, ::tools, THOREAU_MCP_INSTRUCTIONS)

        assertTrue(THOREAU_MCP_INSTRUCTIONS.length <= 4096)
        listOf("open_file", "create_scratch", "notify", "1-based").forEach {
            assertTrue(it in THOREAU_MCP_INSTRUCTIONS, it)
        }
    }

    @Test
    fun `the server lists the tools with their schemas and calls reach the IDE`() {
        Files.writeString(project.resolve("a.txt"), "a")
        val token = tokens.mint(session)
        val server = McpServer(0, tokens, ::tools, THOREAU_MCP_INSTRUCTIONS)
        server.start()
        try {
            val http = McpHttp { server.port }

            val list = http.post(token, "tools/list", requestBody("tools/list"))
            val call =
                http.post(
                    token,
                    "tools/call",
                    requestBody(
                        "tools/call",
                        params = """"name":"open_file","arguments":{"path":"a.txt","line":3,"column":5}""",
                    ),
                    name = "open_file",
                )

            val listed = json(list.body)["result"]["tools"].values().associateBy { it["name"].stringValue() }
            assertEquals(listOf("open_file", "create_scratch", "notify"), listed.keys.toList())
            assertSchema(
                listed.getValue("open_file")["inputSchema"].toString(),
                required = listOf("path"),
                properties = listOf("path", "line", "column", "endLine", "endColumn"),
            )
            assertSchema(
                listed.getValue("create_scratch")["inputSchema"].toString(),
                required = listOf("name", "extension", "content"),
                properties = listOf("name", "extension", "content"),
            )
            assertSchema(
                listed.getValue("notify")["inputSchema"].toString(),
                required = listOf("message"),
                properties = listOf("message"),
            )
            val extension = listed.getValue("create_scratch")["inputSchema"]["properties"]["extension"]
            assertEquals("^[A-Za-z0-9]{1,16}$", extension["pattern"].stringValue())
            listed.values.forEach { assertTrue(it["description"].stringValue().contains("Thoreau")) }
            assertEquals(200, call.status)
            assertEquals(false, json(call.body)["result"]["isError"].booleanValue())
            assertEquals(
                listOf(Opened(project.resolve("a.txt"), McpRange(2, 4, 2, 4), session)),
                actions.opened.toList(),
            )
        } finally {
            server.stop()
        }
    }

    private fun assertSchema(
        schema: String,
        required: List<String>,
        properties: List<String>,
    ) {
        val node = json(schema)
        assertEquals("object", node["type"]?.stringValue(), schema)
        assertEquals(false, node["additionalProperties"]?.booleanValue(), schema)
        assertEquals(required, node["required"].values().map { it.stringValue() })
        assertEquals(properties, node["properties"].propertyNames().toList())
        node["properties"].values().forEach { assertTrue(it["description"].stringValue().isNotBlank(), schema) }
    }
}
