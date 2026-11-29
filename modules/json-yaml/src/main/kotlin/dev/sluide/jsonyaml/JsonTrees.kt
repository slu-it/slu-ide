package dev.sluide.jsonyaml

import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.error.YAMLException
import java.io.StringReader

/** Value trees with offsets, for the schema engine. */
object JsonTrees {
    /**
     * The tree of the JSON [text]: one document covering the text, whose root is null for a blank text. Null when
     * [cancelled] says so (asked every 1024 tokens). An empty list for a syntax error (the checks report it), for
     * [JsonDialect.LINES], which has no tree, and for nesting deeper than [YamlChecks.MAX_DEPTH], as for YAML (the YAML
     * checks report that; the JSON checks have no depth limit). Comments and trailing commas are accepted in every other
     * dialect: the checks flag them in STRICT, the structure is there.
     */
    fun json(
        text: String,
        dialect: JsonDialect,
        cancelled: () -> Boolean,
    ): List<JsonDocument>? {
        if (dialect == JsonDialect.LINES) return emptyList()
        val bom = JsonLines.bomLength(text)
        val builder = JsonTreeBuilder(text)
        val parser = JsonParser(text, builder, cancelled)
        val error =
            try {
                parser.parse(bom, text.length)
            } catch (_: TooDeep) {
                return emptyList()
            }
        if (parser.stopped) return null
        if (error != null) return emptyList()
        return listOf(JsonDocument(builder.root, 0, text.length))
    }

    /**
     * One document per `---` document of the YAML [text], each with the range of its content. Scalars are typed by
     * the YAML 1.2 core schema (`yes` and `on` are strings), aliases are never expanded (a scalar of kind
     * [ScalarKind.ALIAS] named by its anchor; an alias key is a member named `*name`), `<<` is a member like any other
     * and a key that is a collection is named by its source text. A text without any document (blank or only
     * comments) gives one document without a root. Null when [cancelled] says so (asked every 1024 events), an empty
     * list for a syntax error and for nesting deeper than [YamlChecks.MAX_DEPTH] (as the checks refuse it).
     */
    fun yaml(
        text: String,
        cancelled: () -> Boolean,
    ): List<JsonDocument>? {
        val builder = YamlTreeBuilder(text, YamlOffsets(text))
        try {
            var events = 0
            for (event in Yaml(YamlChecks.options()).parse(StringReader(text))) {
                if (++events % CANCEL_INTERVAL == 0 && cancelled()) return null
                if (!builder.accept(event)) return emptyList()
            }
        } catch (_: YAMLException) {
            return emptyList()
        } catch (_: NumberFormatException) {
            // SnakeYAML: an escape cut off at the end of the text, or a \U above 7FFFFFFF: a syntax error
            return emptyList()
        }
        return builder.documents.ifEmpty { listOf(JsonDocument(null, 0, text.length)) }
    }

    private const val CANCEL_INTERVAL = 1024
}
