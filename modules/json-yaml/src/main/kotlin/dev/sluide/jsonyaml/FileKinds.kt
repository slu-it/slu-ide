package dev.sluide.jsonyaml

import java.nio.file.Path
import kotlin.io.path.extension

/** How a JSON file is checked: [STRICT] flags comments and trailing commas, [JSONC] accepts them, [LINES] is JSON Lines. */
enum class JsonDialect { STRICT, JSONC, LINES }

private val linesExtensions = setOf("jsonl", "ndjson")
private val jsoncExtensions = setOf("jsonc", "babelrc", "jshintrc")
private val strictExtensions = setOf("json", "geojson", "tfstate")
private val jsoncNames = setOf("devcontainer.json", ".devcontainer.json", ".eslintrc.json")

/**
 * The dialect of the JSON file at [path], or null when it is none of the files the JSON viewers open (the viewer's
 * extensions, where a dotfile's name counts as the extension, and `Pipfile.lock`) or JSON Lines.
 */
fun jsonDialectOf(path: Path): JsonDialect? {
    val name =
        path.fileName
            ?.toString()
            .orEmpty()
            .lowercase()
    val extension = path.extension.lowercase()
    return when {
        extension in linesExtensions -> JsonDialect.LINES
        extension in jsoncExtensions -> JsonDialect.JSONC
        extension == "json" && isJsoncJson(path, name) -> JsonDialect.JSONC
        extension in strictExtensions || name == "pipfile.lock" -> JsonDialect.STRICT
        else -> null
    }
}

private fun isJsoncJson(
    path: Path,
    name: String,
): Boolean =
    name in jsoncNames ||
        name.startsWith("tsconfig") ||
        name.startsWith("jsconfig") ||
        path.parent
            ?.fileName
            ?.toString()
            .orEmpty()
            .lowercase() == ".vscode"

/** Whether [path] is a YAML file (`.yml` or `.yaml`). */
fun isYamlFile(path: Path): Boolean = path.extension.lowercase() in setOf("yml", "yaml")
