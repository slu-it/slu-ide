package dev.sluide.mcp

import dev.sluide.testsupport.collidingWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.JsonNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The checks a request passes before it is answered, in their order (ADR 0220); each test's input passes all others. */
class McpProtocolChecksTest {
    companion object {
        @JvmStatic
        fun malformedBodies() =
            listOf(
                "{",
                "",
                "not json",
                "{\"jsonrpc\":\"2.0\",} ",
                "{} {}",
                // Deeper than Jackson's nesting limit, and an id longer than its number limit.
                "[".repeat(100_000) + "]".repeat(100_000),
                """{"jsonrpc":"2.0","id":1${"0".repeat(4999)},"method":"tools/list","params":{}}""",
            )
    }

    private val tokens = McpTokens()
    private val session = McpSessionId("session")
    private val token = tokens.mint(session)
    private val tool = FakeTool("notify")
    private val protocol = McpProtocol(tokens, { listOf(tool) }, "", "1")

    private fun bodyOf(response: McpResponse): JsonNode = json(requireNotNull(response.body))

    private fun refusal(vararg headers: Pair<String, String>): McpResponse {
        val admission = protocol.admit(headersOf(*headers))
        return assertIs<Admission.Refused>(admission).response
    }

    private fun handle(
        body: String,
        vararg headers: Pair<String, String>,
    ) = protocol.handle(headersOf(*headers), body.toByteArray(), session)

    private fun assertError(
        status: Int,
        code: Int,
        response: McpResponse,
        id: JsonNode = json("null"),
    ) {
        assertEquals(status, response.status)
        assertEquals(code, bodyOf(response)["error"]["code"].intValue())
        assertEquals(id, bodyOf(response)["id"])
    }

    @Test
    fun `a request with a valid bearer token is admitted for its session, the scheme in any case`() {
        listOf("Bearer $token", "bearer $token").forEach {
            val admission = protocol.admit(headersOf("Authorization" to it))

            assertEquals(session, assertIs<Admission.Admitted>(admission).caller)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["https://evil.example", "null", ""])
    fun `any Origin header is refused with 403, even with a valid token`(origin: String) {
        val response = refusal("Authorization" to "Bearer $token", "Origin" to origin)

        assertEquals(403, response.status)
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["", "Bearer", "Bearer ", "Bearer wrong-token", "Basic dXNlcjpwYXNz", "Token TOKEN", "TOKEN"],
    )
    fun `a missing scheme, another scheme or an unknown token is refused with 401 and a generic body`(value: String) {
        val response = refusal("Authorization" to value.replace("TOKEN", token))

        assertEquals(401, response.status)
        assertEquals("Bearer", response.headers["WWW-Authenticate"])
        assertEquals(
            "Unauthorized: this session's Thoreau MCP token is not valid. Restart the session in Thoreau.",
            bodyOf(response)["error"]["message"].stringValue(),
        )
        assertFalse(token in requireNotNull(response.body))
    }

    @Test
    fun `a request without an Authorization header is refused with 401`() {
        assertEquals(401, refusal().status)
    }

    @Test
    fun `a revoked token is refused with 401`() {
        tokens.revoke(session)

        assertEquals(401, refusal("Authorization" to "Bearer $token").status)
    }

    @Test
    fun `a body over the limit is refused with 413`() {
        val response = protocol.handle(headersOf(*protocolHeaders("tools/list")), null, session)

        assertEquals(413, response.status)
    }

    @ParameterizedTest
    @MethodSource("malformedBodies")
    fun `a body that is not one JSON value, or one over Jackson's limits, is a parse error`(body: String) {
        assertError(400, -32700, handle(body, *protocolHeaders("tools/list")))
    }

    @Test
    fun `a batch is refused as an invalid request, since 2026-07-28 has none`() {
        val batch = "[" + String(requestBody("tools/list")) + "]"

        val response = handle(batch, *protocolHeaders("tools/list"))

        assertError(400, -32600, response)
        assertEquals("Batches are not supported.", bodyOf(response)["error"]["message"].stringValue())
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"id":1,"method":"tools/list","params":{}}""",
            """{"jsonrpc":"1.0","id":1,"method":"tools/list","params":{}}""",
            """{"jsonrpc":2.0,"id":1,"method":"tools/list","params":{}}""",
            """{"jsonrpc":"2.0","id":1,"params":{}}""",
            """{"jsonrpc":"2.0","id":1,"method":5,"params":{}}""",
            """{"jsonrpc":"2.0","id":null,"method":"tools/list","params":{}}""",
            """{"jsonrpc":"2.0","id":1.5,"method":"tools/list","params":{}}""",
            """{"jsonrpc":"2.0","id":{},"method":"tools/list","params":{}}""",
            """{"jsonrpc":"2.0","id":true,"method":"tools/list","params":{}}""",
            """{"jsonrpc":"2.0","id":1,"method":"tools/list","params":[]}""",
            """{"jsonrpc":"2.0","id":1,"method":"tools/list","params":"x"}""",
            "\"tools/list\"",
            "5",
        ],
    )
    fun `a body that is no JSON-RPC 2 request is an invalid request`(body: String) {
        assertError(400, -32600, handle(body, *protocolHeaders("tools/list")))
    }

    @ParameterizedTest
    @CsvSource("tools/list, 200", "tools/call, 400")
    fun `of two method keys the last one counts, also against the Mcp-Method header`(
        header: String,
        status: Int,
    ) {
        val body =
            """{"jsonrpc":"2.0","id":1,"method":"tools/call","method":"tools/list","params":""" +
                """{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}"""

        val response = handle(body, *protocolHeaders(header))

        assertEquals(status, response.status)
        if (status == 200) assertTrue(bodyOf(response)["result"].has("tools"))
    }

    @Test
    fun `a request without params needs them for its protocol version`() {
        val body = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""

        assertError(400, -32020, handle(body, *protocolHeaders("tools/list")), json("1"))
    }

    @Test
    fun `initialize, as Claude Code's legacy negotiation sends it, gets the unsupported-version error`() {
        // The request of list-legacy-negotiation.jsonl, line 2: no Mcp-Method or MCP-Protocol-Version header.
        val body =
            """{"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},""" +
                """"clientInfo":{"name":"claude-code","version":"2.1.358"}},"jsonrpc":"2.0","id":0}"""

        val response = handle(body)

        assertError(400, -32022, response, json("0"))
        assertEquals(
            json("""{"supported":["2026-07-28"],"requested":"2025-11-25"}"""),
            bodyOf(response)["error"]["data"],
        )
    }

    @Test
    fun `initialize gets the unsupported-version error even when it asks for this revision`() {
        val body = String(requestBody("initialize", params = """"protocolVersion":"2026-07-28""""))

        val response = handle(body, *protocolHeaders("initialize"))

        assertError(400, -32022, response, json("1"))
        assertEquals("2026-07-28", bodyOf(response)["error"]["data"]["requested"].stringValue())
    }

    @ParameterizedTest
    @CsvSource(
        nullValues = ["-"],
        value = [
            "-, -, -",
            "2025-11-25, 2026-07-28, 2025-11-25",
            "2025-11-25, -, 2025-11-25",
            "-, 2025-06-18, 2025-06-18",
            "2026-07-29, 2026-07-29, 2026-07-29",
        ],
    )
    fun `a missing or other protocol version gets the unsupported-version error naming it`(
        header: String?,
        meta: String?,
        requested: String?,
    ) {
        val headers = listOfNotNull("Mcp-Method" to "tools/list", header?.let { "MCP-Protocol-Version" to it })

        val response = handle(String(requestBody("tools/list", protocolVersion = meta)), *headers.toTypedArray())

        assertError(400, -32022, response, json("1"))
        val data = bodyOf(response)["error"]["data"]
        assertEquals(json("""["2026-07-28"]"""), data["supported"])
        assertEquals(requested, data["requested"].takeIf { it.isString }?.stringValue())
        assertTrue(data.has("requested"))
    }

    @ParameterizedTest
    @CsvSource(nullValues = ["-"], value = ["2026-07-28, -", "-, 2026-07-28", "2026-07-28, 2025-11-25"])
    fun `a protocol version header that differs from the meta is a header mismatch`(
        header: String?,
        meta: String?,
    ) {
        val headers = listOfNotNull("Mcp-Method" to "tools/list", header?.let { "MCP-Protocol-Version" to it })

        val response = handle(String(requestBody("tools/list", protocolVersion = meta)), *headers.toTypedArray())

        assertError(400, -32020, response, json("1"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "tools/call", "TOOLS/LIST", "MISSING"])
    fun `an Mcp-Method header that differs from the method or is missing is a header mismatch`(method: String) {
        val headers =
            listOfNotNull(
                method.takeIf { it != "MISSING" }?.let { "Mcp-Method" to it },
                "MCP-Protocol-Version" to PROTOCOL_VERSION,
            )

        assertError(400, -32020, handle(String(requestBody("tools/list")), *headers.toTypedArray()), json("1"))
    }

    @ParameterizedTest
    @CsvSource(nullValues = ["-"], value = ["-, notify", "open_file, notify", "notify, -", "-, -", "notify, 5"])
    fun `an Mcp-Name header that differs from the tool call's name or is missing is a header mismatch`(
        header: String?,
        name: String?,
    ) {
        val nameMember = name?.let { if (it == "5") """"name":5""" else """"name":"$it"""" }.orEmpty()
        val body = String(requestBody("tools/call", params = nameMember))

        val response = handle(body, *protocolHeaders("tools/call", header))

        assertError(400, -32020, response, json("1"))
        assertTrue(tool.calls.isEmpty())
    }

    @Test
    fun `an Mcp-Name header on another method than tools call is not checked`() {
        val response = handle(String(requestBody("tools/list")), *protocolHeaders("tools/list", "anything"))

        assertEquals(200, response.status)
    }

    @ParameterizedTest
    @ValueSource(strings = ["resources/list", "ping", "subscriptions/listen", "notifications/initialized2"])
    fun `an unknown method is not found with 404`(method: String) {
        val response = handle(String(requestBody(method)), *protocolHeaders(method))

        assertError(404, -32601, response, json("1"))
        assertEquals(json("""{"code":-32601,"message":"Unknown method: $method"}"""), bodyOf(response)["error"])
    }

    @ParameterizedTest
    @ValueSource(strings = ["server/discover", "tools/list", "tools/call"])
    fun `a method with the hash code of a known one is not found`(known: String) {
        val method = collidingWith(known)

        assertError(404, -32601, handle(String(requestBody(method)), *protocolHeaders(method, "notify")), json("1"))
    }

    @Test
    fun `a notification is checked like a request before it is accepted`() {
        val response =
            handle(
                String(requestBody("notifications/cancelled", id = null, protocolVersion = "2025-11-25")),
                *protocolHeaders("notifications/cancelled"),
            )

        assertEquals(400, response.status)
        assertNull(bodyOf(response)["id"].takeUnless { it.isNull })
    }
}
