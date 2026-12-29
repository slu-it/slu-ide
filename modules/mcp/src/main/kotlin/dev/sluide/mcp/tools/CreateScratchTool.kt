package dev.sluide.mcp.tools

import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.McpTool
import dev.sluide.mcp.McpToolResult
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.io.IOException

private const val MAX_NAME = 100
private const val MAX_CONTENT_BYTES = 1024 * 1024
private val EXTENSION = Regex("[A-Za-z0-9]{1,16}")

/** What a name loses besides [HIDDEN_CHARACTERS]: it is one line. */
private val LINE_BREAKS_AND_TABS = Regex("[\\t\\n\\u2028\\u2029]")

/** `create_scratch`: hands the user a new scratch file with the agent's text (ADR 0220). */
class CreateScratchTool(
    private val actions: McpActions,
) : McpTool {
    override val name = "create_scratch"

    override val description =
        "Creates a scratch file (a file outside the project) with the given content and opens it in the user's IDE, " +
            "Thoreau. Use it to hand over longer generated text the user may keep, such as a draft, a script or a " +
            "report, instead of pasting it. The user sees it in an editor beside this session's terminal. It never " +
            "takes the keyboard focus."

    override val inputSchema: ObjectNode =
        argumentsSchema(
            required = listOf("name", "extension", "content"),
            properties =
                """
                "name": {"type": "string", "minLength": 1, "maxLength": $MAX_NAME,
                  "description": "The file's name without extension, e.g. migration-plan."},
                "extension": {"type": "string", "pattern": "^${EXTENSION.pattern}$", "maxLength": 16,
                  "description": "The extension without a dot, e.g. md. It decides the highlighting."},
                "content": {"type": "string", "maxLength": $MAX_CONTENT_BYTES,
                  "description": "The file's text, at most 1 MiB as UTF-8."}
                """,
        )

    override fun call(
        arguments: JsonNode,
        caller: McpSessionId,
    ): McpToolResult {
        val name = arguments.string("name")
        // Code points, as the schema's maxLength counts.
        if (name == null || name.codePointCount(0, name.length) !in 1..MAX_NAME) {
            return refused("name must be 1 to $MAX_NAME characters.")
        }
        val baseName = name.replace(HIDDEN_CHARACTERS, "").replace(LINE_BREAKS_AND_TABS, "")
        if (baseName.isBlank() || baseName == "." || baseName == ".." || baseName.any { it == '/' || it == '\\' }) {
            return refused("name must be a file name without / or \\, not \".\" or \"..\", with visible characters.")
        }
        val extension = arguments.string("extension")
        if (extension == null || !EXTENSION.matches(extension)) {
            return refused("extension must be 1 to 16 letters and digits, without a dot.")
        }
        val content = arguments.string("content")
        if (content == null || content.toByteArray(Charsets.UTF_8).size > MAX_CONTENT_BYTES) {
            return refused("content must be at most 1 MiB as UTF-8.")
        }
        return answeredInTime {
            try {
                val created = actions.createScratch(baseName, extension, content, caller)
                McpToolResult("Created scratch file $created and opened it in Thoreau.")
            } catch (_: IOException) {
                // Not the exception's message: it may name the user's folders.
                refused("The scratch file could not be created.")
            }
        }
    }
}
