package dev.sluide.mcp

import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.util.TreeMap
import java.util.concurrent.CopyOnWriteArrayList

internal val testMapper: JsonMapper = JsonMapper.builder().build()

internal fun json(text: String): JsonNode = testMapper.readTree(text)

/** Request headers looked up in any case, as the JDK's `Headers` do. */
internal fun headersOf(vararg headers: Pair<String, String>): RequestHeaders {
    val map = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER).apply { putAll(headers) }
    return RequestHeaders { map[it] }
}

/** The protocol headers Claude Code sends with a request of [method] (session-happy.jsonl). */
internal fun protocolHeaders(
    method: String,
    name: String? = null,
): Array<Pair<String, String>> =
    listOfNotNull(
        "mcp-method" to method,
        name?.let { "mcp-name" to it },
        "mcp-protocol-version" to PROTOCOL_VERSION,
    ).toTypedArray()

/** A JSON-RPC request body of [method] with [id] (raw JSON) and [params] (raw JSON members besides `_meta`). */
internal fun requestBody(
    method: String,
    id: String? = "1",
    params: String = "",
    protocolVersion: String? = PROTOCOL_VERSION,
): ByteArray {
    val meta =
        if (protocolVersion == null) "{}" else """{"io.modelcontextprotocol/protocolVersion":"$protocolVersion"}"""
    val members = listOf(""""_meta":$meta""") + listOf(params).filter { it.isNotEmpty() }
    val idMember = id?.let { ""","id":$it""" }.orEmpty()
    return """{"jsonrpc":"2.0"$idMember,"method":"$method","params":{${members.joinToString(",")}}}"""
        .toByteArray()
}

/** A tool that answers with [result], or throws [failure], and records its calls. */
internal class FakeTool(
    override val name: String,
    private val result: McpToolResult = McpToolResult("done"),
    private val failure: Throwable? = null,
) : McpTool {
    val calls = CopyOnWriteArrayList<Pair<JsonNode, McpSessionId>>()

    override val description = "The $name tool."

    override val inputSchema: ObjectNode =
        json("""{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}""") as ObjectNode

    override fun call(
        arguments: JsonNode,
        caller: McpSessionId,
    ): McpToolResult {
        calls += arguments to caller
        failure?.let { throw it }
        return result
    }
}
