package dev.sluide.mcp

import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.JsonNodeFactory
import tools.jackson.databind.node.ObjectNode

private val log = System.getLogger(McpProtocol::class.java.name)

// Jackson 3 refuses a second value after the first (FAIL_ON_TRAILING_TOKENS is on by default; tested).
private val mapper: JsonMapper = JsonMapper.builder().build()
private val nodes = JsonNodeFactory.instance

private const val PARSE_ERROR = -32700
private const val INVALID_REQUEST = -32600
private const val METHOD_NOT_FOUND = -32601
private const val INVALID_PARAMS = -32602
private const val HEADER_MISMATCH = -32020
private const val UNSUPPORTED_VERSION = -32022

private const val MAX_INSTRUCTIONS = 4096

/** Throws [IllegalArgumentException] for [instructions] longer than the server may send. */
internal fun requireShortEnough(instructions: String) {
    require(instructions.length <= MAX_INSTRUCTIONS) {
        "The instructions must be at most $MAX_INSTRUCTIONS characters long."
    }
}

/** The code of the recordings' 401 body, from JSON-RPC's range for servers. */
private const val UNAUTHORIZED = -32001

private val TOO_MANY_CALLS = McpToolResult("Too many calls; wait a few seconds.", isError = true)

/** The one protocol revision the server speaks (ADR 0220). */
internal const val PROTOCOL_VERSION = "2026-07-28"

/** The largest request body the server reads. */
internal const val MAX_BODY_BYTES = 2 * 1024 * 1024

/** The first value of a request header, by its name in any case (HTTP/2 clients send them in lower case). */
internal fun interface RequestHeaders {
    fun first(name: String): String?
}

/** What to answer: an HTTP [status], a JSON [body] (`null`: none) and extra [headers]. */
internal class McpResponse(
    val status: Int,
    val body: String?,
    val headers: Map<String, String> = emptyMap(),
)

/** Whether a request may go on to [McpProtocol.handle], and for which session. */
internal sealed interface Admission {
    class Admitted(
        val caller: McpSessionId,
    ) : Admission

    class Refused(
        val response: McpResponse,
    ) : Admission
}

/** A request's JSON-RPC envelope: [id] (`null`: a notification), [method] and [params]. */
private class Request(
    val id: JsonNode?,
    val method: String,
    val params: ObjectNode,
)

/**
 * The Model Context Protocol, revision 2026-07-28 only, as Claude Code 2.1.358 speaks it over Streamable HTTP (ADR
 * 0220, recordings in the tests' `claude-code-mcp`): stateless JSON-RPC requests, each answered on its own with JSON.
 */
internal class McpProtocol(
    private val tokens: McpTokens,
    private val tools: () -> List<McpTool>,
    private val instructions: String,
    private val version: String,
    private val calls: CallLimit = CallLimit(),
) {
    init {
        requireShortEnough(instructions)
    }

    /** Checks the headers that decide whether a request is heard at all: `Origin`, then the bearer token. */
    fun admit(headers: RequestHeaders): Admission {
        // Agents send no Origin (session-happy.jsonl); a web page's request always has one, also an empty or "null" one.
        if (headers.first("Origin") != null) {
            return Admission.Refused(error(403, null, INVALID_REQUEST, "Requests from web pages are refused."))
        }
        val credentials = headers.first("Authorization") ?: return Admission.Refused(unauthorized())
        // The scheme in any case (RFC 9110).
        if (!credentials.startsWith("Bearer ", ignoreCase = true)) return Admission.Refused(unauthorized())
        val caller =
            tokens.sessionOf(credentials.substring("Bearer ".length)) ?: return Admission.Refused(unauthorized())
        return Admission.Admitted(caller)
    }

    /**
     * 401 with a body Claude Code shows the user verbatim (list-unauth.jsonl): generic, never the token. The header
     * is the one the recordings answered with; Claude then reports the configured header as rejected.
     */
    private fun unauthorized(): McpResponse {
        val response =
            error(
                401,
                null,
                UNAUTHORIZED,
                "Unauthorized: this session's Thoreau MCP token is not valid. Restart the session in Thoreau.",
            )
        return McpResponse(response.status, response.body, mapOf("WWW-Authenticate" to "Bearer"))
    }

    /** Answers the request with [body] (`null`: larger than [MAX_BODY_BYTES]) from the admitted [caller]. */
    fun handle(
        headers: RequestHeaders,
        body: ByteArray?,
        caller: McpSessionId,
    ): McpResponse {
        if (body == null) return error(413, null, INVALID_REQUEST, "The request is larger than 2 MiB.")
        val tree = parse(body) ?: return error(400, null, PARSE_ERROR, "The request is not one JSON value.")
        // The revision's schema knows no batches: a JSONRPCMessage is one request, notification or response.
        if (tree.isArray) return error(400, null, INVALID_REQUEST, "Batches are not supported.")
        val request =
            request(tree) ?: return error(400, null, INVALID_REQUEST, "The request is no JSON-RPC 2.0 request.")
        unsupportedVersion(headers, request)?.let { return it }
        headerMismatch(headers, request)?.let { return it }
        val id = request.id ?: return McpResponse(202, null)
        return when (request.method) {
            "server/discover" -> result(id, discovery())

            "tools/list" -> result(id, toolList())

            "tools/call" -> toolCall(id, request.params, caller)

            // 404, as the transport has it for a method the server does not know.
            else -> error(404, id, METHOD_NOT_FOUND, "Unknown method: ${request.method}")
        }
    }

    private fun parse(body: ByteArray): JsonNode? =
        try {
            mapper.readTree(body).takeUnless { it.isMissingNode }
        } catch (_: JacksonException) {
            null
        }

    /** The envelope of [tree] if it is a JSON-RPC 2.0 request or notification, with an object as params if any. */
    private fun request(tree: JsonNode): Request? {
        if (tree.text("jsonrpc") != "2.0") return null
        val method = tree.text("method") ?: return null
        val id = tree["id"]
        if (id != null && !id.isString && !id.isIntegralNumber) return null
        val params = tree["params"] ?: nodes.objectNode()
        return if (params is ObjectNode) Request(id, method, params) else null
    }

    /**
     * The unsupported-version error unless the request asks for [PROTOCOL_VERSION], by its `MCP-Protocol-Version`
     * header or else its meta. `initialize` always gets it, naming the version it asks for: the legacy handshake is how
     * an older client (or `MCP_PROTOCOL_NEGOTIATION=legacy`) starts, and the error ends it clearly
     * (list-legacy-negotiation.jsonl).
     */
    private fun unsupportedVersion(
        headers: RequestHeaders,
        request: Request,
    ): McpResponse? {
        val requested =
            if (request.method == "initialize") {
                request.params.text("protocolVersion")
            } else {
                headers.first("MCP-Protocol-Version") ?: metaVersion(request)
            }
        if (request.method != "initialize" && requested == PROTOCOL_VERSION) return null
        val data = nodes.objectNode().put("requested", requested)
        data.putArray("supported").add(PROTOCOL_VERSION)
        return error(
            400,
            request.id,
            UNSUPPORTED_VERSION,
            "Unsupported protocol version: this server speaks only $PROTOCOL_VERSION.",
            data,
        )
    }

    /** The header-mismatch error if a protocol header is missing or differs from the body (the revision requires them). */
    private fun headerMismatch(
        headers: RequestHeaders,
        request: Request,
    ): McpResponse? {
        val name = headers.first("Mcp-Name")
        val mismatch =
            when {
                headers.first("MCP-Protocol-Version") != metaVersion(request) -> "MCP-Protocol-Version"
                headers.first("Mcp-Method") != request.method -> "Mcp-Method"
                request.method == "tools/call" && (name == null || name != toolName(request)) -> "Mcp-Name"
                else -> return null
            }
        return error(400, request.id, HEADER_MISMATCH, "The $mismatch header is missing or does not match the body.")
    }

    private fun toolName(request: Request): String? = request.params.text("name")

    private fun metaVersion(request: Request): String? =
        request.params.path("_meta").text("io.modelcontextprotocol/protocolVersion")

    /** The string at [name], `null` when it is missing or no string. */
    private fun JsonNode.text(name: String): String? = path(name).stringValue(null)

    private fun discovery(): ObjectNode =
        complete().apply {
            putArray("supportedVersions").add(PROTOCOL_VERSION)
            // `tools` without `listChanged`: that would make the client open a `subscriptions/listen` stream.
            putObject("capabilities").putObject("tools")
            val serverInfo = putObject("_meta").putObject("io.modelcontextprotocol/serverInfo")
            serverInfo.put("name", "thoreau").put("version", version)
            put("instructions", instructions)
            cacheable()
        }

    private fun toolList(): ObjectNode =
        complete().apply {
            val list = putArray("tools")
            tools().forEach { tool ->
                list
                    .addObject()
                    .put("name", tool.name)
                    .put("description", tool.description)
                    .set("inputSchema", tool.inputSchema)
            }
            cacheable()
        }

    private fun toolCall(
        id: JsonNode,
        params: ObjectNode,
        caller: McpSessionId,
    ): McpResponse {
        val name = params.text("name")
        val tool =
            tools().firstOrNull { it.name == name } ?: return error(200, id, INVALID_PARAMS, "Unknown tool: $name")
        val arguments = params["arguments"] ?: nodes.objectNode()
        if (!arguments.isObject) return error(200, id, INVALID_PARAMS, "The arguments must be an object.")
        if (!calls.tryCall(caller)) return result(id, toolResult(TOO_MANY_CALLS))
        val result =
            try {
                tool.call(arguments, caller)
            } catch (_: InterruptedException) {
                // The server is stopping and has closed the connection, so the result never arrives; the INFO line
                // remains. The request thread keeps its interrupt.
                Thread.currentThread().interrupt()
                log.log(System.Logger.Level.INFO, "MCP tool $name was interrupted")
                McpToolResult("The tool $name was interrupted.", isError = true)
            } catch (e: Exception) {
                // The exception, not the arguments: they may hold what the agent read. An Error is left to the server.
                log.log(System.Logger.Level.ERROR, "MCP tool $name failed", e)
                McpToolResult("The tool $name failed; the Thoreau log has the details.", isError = true)
            }
        return result(id, toolResult(result))
    }

    private fun toolResult(result: McpToolResult): ObjectNode =
        complete().apply {
            putArray("content").addObject().put("type", "text").put("text", result.text)
            put("isError", result.isError)
        }

    private fun complete(): ObjectNode = nodes.objectNode().put("resultType", "complete")

    /** The fields of a result the client may cache: never, and only for this caller. */
    private fun ObjectNode.cacheable() {
        put("ttlMs", 0)
        put("cacheScope", "private")
    }

    private fun result(
        id: JsonNode,
        result: ObjectNode,
    ) = McpResponse(200, envelope(id).set("result", result).toString())

    private fun error(
        status: Int,
        id: JsonNode?,
        code: Int,
        message: String,
        data: JsonNode? = null,
    ): McpResponse {
        val error = nodes.objectNode().put("code", code).put("message", message)
        data?.let { error.set("data", it) }
        return McpResponse(status, envelope(id).set("error", error).toString())
    }

    private fun envelope(id: JsonNode?): ObjectNode =
        // Jackson puts a JSON null for a null id.
        nodes.objectNode().put("jsonrpc", "2.0").set("id", id)
}
