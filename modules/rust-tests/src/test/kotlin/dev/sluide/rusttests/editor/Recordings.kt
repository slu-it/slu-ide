package dev.sluide.rusttests.editor

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Path

/** The project folder the recordings' `${PROJECT}` stands for in these tests. */
internal val PROJECT: Path = Path.of("/work/project")

/** One line of a recording in `src/test/resources/rust-analyzer` (`record-lsp.sh`): its [line] number from 1. */
internal class Recorded(
    val line: Int,
    val dir: String,
    val message: JsonObject,
) {
    val method: String? get() = message.get("method")?.asString
    val id: JsonElement? get() = message.get("id")
}

/** The lines of the recording [name] (`runnables-files`), in order, `${PROJECT}` replaced with [project]. */
internal fun recording(
    name: String,
    project: Path = PROJECT,
): List<Recorded> {
    val text =
        checkNotNull(Recorded::class.java.getResourceAsStream("/rust-analyzer/$name.jsonl")) { "no recording $name" }
            .use { it.readAllBytes().toString(Charsets.UTF_8) }
            .replace("\${PROJECT}", project.toString())
    return text.lines().filter { it.isNotBlank() }.mapIndexed { index, line ->
        val entry = JsonParser.parseString(line).asJsonObject
        Recorded(index + 1, entry.get("dir").asString, entry.getAsJsonObject("msg"))
    }
}

/** The result of the response to the `experimental/runnables` request on line [requestLine] of the recording [name]. */
internal fun runnablesAnswer(
    name: String,
    requestLine: Int,
    project: Path = PROJECT,
): JsonElement {
    val lines = recording(name, project)
    val request = lines[requestLine - 1]
    check(request.dir == "in" && request.method == "experimental/runnables") { "L$requestLine is no runnables request" }
    return lines.first { it.dir == "out" && it.method == null && it.id == request.id }.message.get("result")
}
