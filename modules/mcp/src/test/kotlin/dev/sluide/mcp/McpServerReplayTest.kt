package dev.sluide.mcp

import org.junit.jupiter.api.AfterEach
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.net.http.HttpRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Replays the requests Claude Code 2.1.358 sent to the spike's stub server (`claude-code-mcp/`, README.md there) and
 * checks that the answers have the shape the stub's had, which Claude accepted.
 */
class McpServerReplayTest {
    private val tokens = McpTokens()
    private val session = McpSessionId("session")
    private val token = tokens.mint(session)
    private var tools: List<McpTool> = emptyList()
    private val server = McpServer(0, tokens, { tools }, "Use the tools.").apply { start() }
    private val http = McpHttp { server.port }

    @AfterEach
    fun stopServer() = server.stop()

    /** One HTTP exchange of a recording: the request line (`dir: in`) and the response line after it. */
    private class Exchange(
        val request: JsonNode,
        val response: JsonNode,
    )

    private fun recording(name: String): List<Exchange> {
        val lines =
            requireNotNull(javaClass.getResource("/claude-code-mcp/$name"))
                .readText()
                .lines()
                .filter(String::isNotBlank)
                .map(::json)
                .filter { it["dir"].stringValue() in setOf("in", "out") }
        return lines.chunked(2).map { (request, response) ->
            assertEquals("in", request["dir"].stringValue())
            assertEquals("out", response["dir"].stringValue())
            Exchange(request, response)
        }
    }

    /** Sends a recorded request as Claude sent it, its bearer token replaced by [bearer]. */
    private fun send(
        request: JsonNode,
        bearer: String?,
    ): McpHttp.Answer {
        // The client sets these itself (HttpClient refuses to).
        val restricted = setOf("host", "connection", "content-length")
        val headers =
            request["headers"]
                .values()
                .map { it[0].stringValue() to it[1].stringValue() }
                .filter { it.first.lowercase() !in restricted }
                .map { (name, value) ->
                    if (bearer != null &&
                        name.equals("Authorization", ignoreCase = true)
                    ) {
                        name to "Bearer $bearer"
                    } else {
                        name to value
                    }
                }
        return http.send(
            method = request["method"].stringValue(),
            path = request["path"].stringValue(),
            body = HttpRequest.BodyPublishers.ofString(request["body"].toString()),
            headers = headers,
        )
    }

    private fun header(
        line: JsonNode,
        name: String,
    ): String? =
        line["headers"]
            .values()
            .firstOrNull {
                it[0].stringValue().equals(name, ignoreCase = true)
            }?.get(1)
            ?.stringValue()

    /** Checks the parts of [answer] that the recorded response had: status, id, error code and data, or the result. */
    private fun assertShape(
        recorded: JsonNode,
        answer: McpHttp.Answer,
        result: (recorded: ObjectNode, ours: ObjectNode) -> Unit = { _, _ -> },
    ) {
        assertEquals(recorded["status"].intValue(), answer.status)
        val ours = json(answer.body)
        val expected = recorded["body"]
        assertEquals(expected["id"], ours["id"])
        if (expected.has("error")) {
            assertEquals(expected["error"]["code"], ours["error"]["code"])
            expected["error"]["data"]?.let { assertEquals(it, ours["error"]["data"]) }
        } else {
            result(expected["result"] as ObjectNode, ours["result"] as ObjectNode)
        }
    }

    private fun ObjectNode.minus(vararg names: String): ObjectNode = deepCopy().apply { names.forEach { remove(it) } }

    /** A tool with the name, description and schema of a tool in the recorded tools/list response. */
    private class RecordedTool(
        recorded: JsonNode,
        private val answer: McpToolResult,
    ) : McpTool {
        override val name: String = recorded["name"].stringValue()
        override val description: String = recorded["description"].stringValue()
        override val inputSchema = recorded["inputSchema"] as ObjectNode
        val calls = mutableListOf<Pair<JsonNode, McpSessionId>>()

        override fun call(
            arguments: JsonNode,
            caller: McpSessionId,
        ): McpToolResult {
            calls += arguments to caller
            return answer
        }
    }

    @Test
    fun `Claude Code's session start and tool calls get the answers the recording shows`() {
        val exchanges = recording("session-happy.jsonl")
        val (discover, list, notify, openFile, createScratch) = exchanges
        // The tools of the recorded tools/list, answering as the stub did; create_scratch is not offered, so its call
        // is an unknown tool, the -32602 error the stub answered with (session-happy.jsonl, line 11).
        val recordedTools = list.response["body"]["result"]["tools"]
        val notifyTool = RecordedTool(recordedTools[2], McpToolResult("Notified the user."))
        val openTool =
            RecordedTool(recordedTools[0], McpToolResult("No such file in the project: a.txt", isError = true))
        tools = listOf(openTool, notifyTool)

        assertShape(discover.response, send(discover.request, token)) { recorded, ours ->
            assertEquals(recorded.minus("_meta", "instructions"), ours.minus("_meta", "instructions"))
            assertEquals(json("""{"tools":{}}"""), ours["capabilities"])
            assertEquals("thoreau", ours["_meta"]["io.modelcontextprotocol/serverInfo"]["name"].stringValue())
        }
        assertShape(list.response, send(list.request, token)) { recorded, ours ->
            val offered = recorded["tools"].values().filter { it["name"].stringValue() != "create_scratch" }
            assertEquals(offered, ours["tools"].values().toList())
            // The stub sent its serverInfo here too; the revision does not ask for it.
            assertEquals(recorded.minus("_meta", "tools"), ours.minus("tools"))
        }
        listOf(notify, openFile).forEach { call ->
            assertShape(call.response, send(call.request, token)) { recorded, ours ->
                assertEquals(recorded["resultType"], ours["resultType"])
                assertEquals(recorded["content"], ours["content"])
                assertEquals(recorded["isError"]?.booleanValue() ?: false, ours["isError"].booleanValue())
            }
        }
        assertShape(createScratch.response, send(createScratch.request, token))

        assertEquals(listOf(notify.request["body"]["params"]["arguments"] to session), notifyTool.calls)
        assertEquals(listOf(openFile.request["body"]["params"]["arguments"] to session), openTool.calls)
        // Claude's headers arrive in lower case (line 2), and its _meta has keys no revision defines (line 4).
        assertEquals("server/discover", header(discover.request, "mcp-method"))
        assertTrue(list.request["body"]["params"]["_meta"].has("com.anthropic/tool-search"))
    }

    @Test
    fun `the legacy initialize of MCP_PROTOCOL_NEGOTIATION=legacy gets the unsupported-version error`() {
        val (initialize) = recording("list-legacy-negotiation.jsonl")

        val answer = send(initialize.request, token)

        assertShape(initialize.response, answer)
        assertNotNull(json(answer.body)["error"]["data"])
    }

    @Test
    fun `a token the server does not know gets 401 on discover and on the initialize fallback`() {
        val exchanges = recording("list-unauth.jsonl")

        exchanges.forEach { exchange ->
            // The recorded token is not one of ours.
            val answer = send(exchange.request, bearer = null)

            assertShape(exchange.response, answer)
            assertEquals(header(exchange.response, "WWW-Authenticate"), answer.headers["www-authenticate"]?.single())
        }
        assertEquals(2, exchanges.size)
    }
}
