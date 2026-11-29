package dev.sluide.jsonyaml

/** A tree as one line for the tables: `{a@1-4: integer:1@6-7}@0-8`, `[..]@s-e`, `kind:text@s-e`. */
internal fun dump(value: JsonValue?): String =
    when (value) {
        null -> {
            "none"
        }

        is JsonScalar -> {
            "${value.kind.name.lowercase()}:${value.text}@${value.start}-${value.end}"
        }

        is JsonArray -> {
            value.items.joinToString(", ", "[", "]@${value.start}-${value.end}") { dump(it) }
        }

        is JsonObject -> {
            value.members.joinToString(", ", "{", "}@${value.start}-${value.end}") {
                "${it.key}@${it.keyStart}-${it.keyEnd}: ${dump(it.value)}"
            }
        }
    }

internal fun dump(documents: List<JsonDocument>?): String =
    documents?.joinToString(" | ") { "${dump(it.root)} doc@${it.start}-${it.end}" } ?: "cancelled"
