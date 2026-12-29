package dev.sluide.mcp.tools

import dev.sluide.mcp.McpSessionId
import dev.sluide.mcp.McpTool
import dev.sluide.mcp.McpToolResult
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

private const val MAX_PATH = 4096
private const val NO_PROJECT = "No project folder is open in Thoreau."

/**
 * `open_file`: shows a file of the project to the user (ADR 0220). Only a regular file whose real path (symlinks
 * resolved) is inside the real path of [projectFolder] is opened. A path that is outside the folder as spelled is
 * refused before any file system lookup, so that the answer tells nothing about files elsewhere and no automounted
 * host is contacted. Its texts may name the path: they go to the agent only, never to the log. [projectFolder] is
 * asked on every call, on the request thread.
 */
class OpenFileTool(
    private val projectFolder: () -> Path?,
    private val actions: McpActions,
) : McpTool {
    override val name = "open_file"

    override val description =
        "Opens a file of the project in the user's IDE, Thoreau, and scrolls to a place in it. Use it to show the " +
            "user the code an answer, a change or a problem is about. The user sees the file in an editor beside " +
            "this session's terminal, with the range selected when an end is given. It never takes the keyboard focus."

    override val inputSchema: ObjectNode =
        argumentsSchema(
            required = listOf("path"),
            properties =
                """
                "path": {"type": "string", "minLength": 1, "maxLength": $MAX_PATH,
                  "description": "A file inside the project: relative to the project folder, or absolute."},
                "line": {"type": "integer", "minimum": 1, "description": "The line to show, 1-based."},
                "column": {"type": "integer", "minimum": 1,
                  "description": "The column in that line, 1-based. Needs line."},
                "endLine": {"type": "integer", "minimum": 1,
                  "description": "The line a selection ends in. Needs line, column and endColumn."},
                "endColumn": {"type": "integer", "minimum": 1,
                  "description": "The column the selection ends before. Needs line, column and endLine."}
                """,
        )

    /** The file to hand to the IDE and its [name] relative to the project, or why it is [Refused]. */
    private sealed interface Target {
        class Found(
            val file: Path,
            val name: Path,
        ) : Target

        class Refused(
            val text: String,
        ) : Target
    }

    override fun call(
        arguments: JsonNode,
        caller: McpSessionId,
    ): McpToolResult {
        val path = arguments.string("path")
        if (path.isNullOrBlank() || path.length > MAX_PATH) {
            return refused("path must be a non-blank string of at most $MAX_PATH characters.")
        }
        listOf("line", "column", "endLine", "endColumn").forEach { argument ->
            val value = arguments[argument] ?: return@forEach
            if (!value.isIntegralNumber || !value.canConvertToInt() || value.intValue() < 1) {
                return refused("$argument must be an integer from 1 to ${Int.MAX_VALUE}.")
            }
        }
        val hasColumn = arguments.has("column")
        if (hasColumn && !arguments.has("line")) return refused("column needs line.")
        val hasEnd = arguments.has("endLine") || arguments.has("endColumn")
        if (hasEnd && !(hasColumn && arguments.has("endLine") && arguments.has("endColumn"))) {
            return refused("endLine and endColumn need each other, line and column.")
        }
        return when (val target = target(path)) {
            is Target.Refused -> refused(target.text)
            is Target.Found -> open(target, range(arguments), caller)
        }
    }

    /** The 0-based range of the checked [arguments], `null` without a line. */
    private fun range(arguments: JsonNode): McpRange? {
        val line = arguments["line"]?.intValue() ?: return null
        val column = arguments["column"]?.intValue() ?: 1
        val endLine = arguments["endLine"]?.intValue() ?: line
        val endColumn = arguments["endColumn"]?.intValue() ?: column
        return McpRange(line - 1, column - 1, endLine - 1, endColumn - 1)
    }

    private fun open(
        target: Target.Found,
        range: McpRange?,
        caller: McpSessionId,
    ): McpToolResult =
        answeredInTime {
            if (actions.openFile(target.file, range, caller)) {
                val place = range?.let { " at line ${it.startLine + 1L}" }.orEmpty()
                McpToolResult("Opened ${target.name}$place in Thoreau.")
            } else {
                refused("Thoreau cannot show this file.")
            }
        }

    /**
     * The file [path] names in the project. It is handed on under the project folder's own spelling, with the links
     * inside the project resolved.
     */
    private fun target(path: String): Target {
        val root = projectFolder() ?: return Target.Refused(NO_PROJECT)
        val realRoot =
            try {
                root.toRealPath()
            } catch (_: IOException) {
                return Target.Refused(NO_PROJECT)
            }
        val given =
            try {
                Path.of(path)
            } catch (_: InvalidPathException) {
                return Target.Refused("The path is not a valid file path.")
            }
        val full = root.resolve(given)
        val spelled = full.normalize()
        if (!spelled.startsWith(root) && !spelled.startsWith(realRoot)) {
            return Target.Refused(
                if (given.isAbsolute) {
                    "$path is not inside the project folder."
                } else {
                    "$path leads out of the project folder."
                },
            )
        }
        val linkedOut = "$path leads out of the project folder through a symbolic link."
        val real =
            try {
                // The path that was checked: in the one as given, `..` would be resolved after a link before it.
                spelled.toRealPath()
            } catch (_: IOException) {
                // A link that cannot be followed gets the text of one that leads out: whether its target exists is
                // nothing the agent may learn.
                val linked =
                    generateSequence(spelled) { it.parent }
                        .takeWhile { it != root }
                        .any(Files::isSymbolicLink)
                return Target.Refused(if (linked) linkedOut else "There is no file $path in the project.")
            }
        if (!real.startsWith(realRoot)) return Target.Refused(linkedOut)
        if (!Files.isRegularFile(real)) return Target.Refused("$path is not a file; open_file opens files only.")
        val name = realRoot.relativize(real)
        return Target.Found(root.resolve(name), name)
    }
}
