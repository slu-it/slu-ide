package dev.sluide.mcp

import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.JsonNode
import java.io.IOException
import java.util.logging.Level
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class McpProtocolTest {
    companion object {
        @JvmStatic
        fun failures() = listOf(IllegalStateException("broken"), IOException("disk gone"), Exception("checked"))
    }

    private val caller = McpSessionId("caller")
    private var tools: List<McpTool> = emptyList()
    private val protocol = McpProtocol(McpTokens(), { tools }, "Use the tools.", "1.2.3")

    private fun send(
        method: String,
        id: String? = "1",
        params: String = "",
        name: String? = null,
    ) = protocol.handle(headersOf(*protocolHeaders(method, name)), requestBody(method, id, params), caller)

    private fun bodyOf(response: McpResponse): JsonNode = json(requireNotNull(response.body))

    private fun callTool(
        name: String,
        arguments: String = """{"path":"a.txt"}""",
    ) = send("tools/call", params = """"name":"$name","arguments":$arguments""", name = name)

    @Test
    fun `discover answers with exactly the revision's fields, tools without listChanged`() {
        val response = send("server/discover", id = "\"server-discover-probe-1\"")

        assertEquals(200, response.status)
        assertEquals(
            json(
                """
                {"jsonrpc":"2.0","id":"server-discover-probe-1","result":{
                  "resultType":"complete","supportedVersions":["2026-07-28"],"capabilities":{"tools":{}},
                  "_meta":{"io.modelcontextprotocol/serverInfo":{"name":"thoreau","version":"1.2.3"}},
                  "instructions":"Use the tools.","ttlMs":0,"cacheScope":"private"}}
                """,
            ),
            bodyOf(response),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["0", "7", "\"abc\"", "\"\""])
    fun `the request's id is echoed as it came, string or integer`(id: String) {
        val response = send("tools/list", id = id)

        assertEquals(json(id), bodyOf(response)["id"])
    }

    @Test
    fun `tools list names each tool's name, description and input schema, read when asked`() {
        val open = FakeTool("open_file")
        val notify = FakeTool("notify")
        tools = listOf(open, notify)

        val response = send("tools/list")

        assertEquals(200, response.status)
        val result = bodyOf(response)["result"]
        assertEquals("complete", result["resultType"].stringValue())
        assertEquals(0, result["ttlMs"].intValue())
        assertEquals("private", result["cacheScope"].stringValue())
        assertEquals(listOf("open_file", "notify"), result["tools"].values().map { it["name"].stringValue() })
        assertEquals("The notify tool.", result["tools"][1]["description"].stringValue())
        assertEquals(open.inputSchema, result["tools"][0]["inputSchema"])
        assertNull(result["nextCursor"])
    }

    @Test
    fun `a tool call runs the tool with its arguments for the caller and answers with its text`() {
        val tool = FakeTool("open_file", McpToolResult("Opened a.txt."))
        tools = listOf(tool)

        val response = callTool("open_file", """{"path":"a.txt","line":3}""")

        assertEquals(200, response.status)
        assertEquals(listOf(json("""{"path":"a.txt","line":3}""") to caller), tool.calls)
        assertEquals(
            json("""{"resultType":"complete","content":[{"type":"text","text":"Opened a.txt."}],"isError":false}"""),
            bodyOf(response)["result"],
        )
    }

    @Test
    fun `a tool's error result is a result with isError`() {
        tools = listOf(FakeTool("open_file", McpToolResult("No such file in the project: a.txt", isError = true)))

        val result = bodyOf(callTool("open_file"))["result"]

        assertTrue(result["isError"].booleanValue())
        assertEquals("No such file in the project: a.txt", result["content"][0]["text"].stringValue())
    }

    @Test
    fun `a tool call without arguments gives the tool an empty object`() {
        val tool = FakeTool("notify")
        tools = listOf(tool)

        send("tools/call", params = """"name":"notify"""", name = "notify")

        assertEquals(json("{}"), tool.calls.single().first)
    }

    @ParameterizedTest
    @ValueSource(strings = ["[]", "\"a.txt\"", "null"])
    fun `arguments that are not an object are invalid params, and the tool is not run`(arguments: String) {
        val tool = FakeTool("open_file")
        tools = listOf(tool)

        val response = callTool("open_file", arguments)

        assertEquals(200, response.status)
        assertEquals(-32602, bodyOf(response)["error"]["code"].intValue())
        assertTrue(tool.calls.isEmpty())
    }

    @Test
    fun `an unknown tool is invalid params with a message`() {
        tools = listOf(FakeTool("open_file"))

        val response = callTool("delete_everything")

        assertEquals(200, response.status)
        val error = bodyOf(response)["error"]
        assertEquals(-32602, error["code"].intValue())
        assertEquals("Unknown tool: delete_everything", error["message"].stringValue())
        assertEquals(json("1"), bodyOf(response)["id"])
    }

    @ParameterizedTest
    @MethodSource("failures")
    fun `a tool that throws an exception gives a generic error result, logged without the arguments`(
        failure: Exception,
    ) {
        tools = listOf(FakeTool("open_file", failure = failure))

        LogCapture(McpProtocol::class.java.name).use { log ->
            val response = callTool("open_file", """{"path":"secret-argument.txt"}""")

            assertEquals(200, response.status)
            val result = bodyOf(response)["result"]
            assertTrue(result["isError"].booleanValue())
            assertEquals(
                "The tool open_file failed; the Thoreau log has the details.",
                result["content"][0]["text"].stringValue(),
            )
            assertEquals(listOf(Level.SEVERE to "MCP tool open_file failed"), log.lines)
            assertEquals(listOf<Throwable>(failure), log.thrown)
            assertFalse(log.lines.any { "secret-argument" in it.second })
        }
    }

    @Test
    fun `a tool that is interrupted gives an error result and keeps the thread's interrupt`() {
        tools = listOf(FakeTool("open_file", failure = InterruptedException()))

        LogCapture(McpProtocol::class.java.name).use { log ->
            val response = callTool("open_file")
            val interrupted = Thread.interrupted()

            assertTrue(interrupted)
            val result = bodyOf(response)["result"]
            assertTrue(result["isError"].booleanValue())
            assertEquals("The tool open_file was interrupted.", result["content"][0]["text"].stringValue())
            assertEquals(listOf(Level.INFO to "MCP tool open_file was interrupted"), log.lines)
        }
    }

    @Test
    fun `a notification without an id is accepted with no body`() {
        val response = send("notifications/cancelled", id = null)

        assertEquals(202, response.status)
        assertNull(response.body)
    }

    @Test
    fun `a call over the limit is an error result and does not run the tool`() {
        val limit = CallLimit(max = 2, clock = { 0 })
        val tool = FakeTool("notify")
        val limited = McpProtocol(McpTokens(), { listOf(tool) }, "", "1", limit)

        fun call() =
            limited.handle(
                headersOf(*protocolHeaders("tools/call", "notify")),
                requestBody("tools/call", params = """"name":"notify","arguments":{}"""),
                caller,
            )

        repeat(2) { call() }
        val response = call()

        assertEquals(200, response.status)
        assertEquals(
            json(
                """{"resultType":"complete","content":[{"type":"text","text":"Too many calls; wait a few seconds."}],"isError":true}""",
            ),
            bodyOf(response)["result"],
        )
        assertEquals(2, tool.calls.size)
    }

    @Test
    fun `instructions longer than 4096 characters are refused`() {
        McpProtocol(McpTokens(), { tools }, "x".repeat(4096), "1")

        val error =
            assertFailsWith<IllegalArgumentException> { McpProtocol(McpTokens(), { tools }, "x".repeat(4097), "1") }
        assertEquals("The instructions must be at most 4096 characters long.", error.message)
    }
}
