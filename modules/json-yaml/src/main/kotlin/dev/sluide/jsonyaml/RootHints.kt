package dev.sluide.jsonyaml

/**
 * What names the schema of a document, read from the text without a tree (ADR 0200): typed text is usually invalid,
 * so the tree is missing exactly while completion and the status need the hints. One linear pass over the text, no
 * recursion.
 */
object RootHints {
    private class StringEnd(
        val end: Int,
        val closed: Boolean,
    )

    /**
     * The `$schema` of a JSON [text] as the tree reads it: the last member of the root object, at depth 1, named
     * `$schema`, null when its value is no closed string. Comments and unclosed strings (they end at a line break) are
     * skipped like the completion places skip them, stray tokens are ignored; null for JSON Lines and when there is
     * none.
     */
    fun json(
        text: String,
        dialect: JsonDialect?,
    ): String? {
        if (dialect == JsonDialect.LINES) return null
        var pos = 0
        var depth = 0
        var started = false
        var rootObject = false
        var expectKey = false
        var schema: String? = null
        while (pos < text.length) {
            val c = text[pos]
            when {
                c.isWhitespace() -> {
                    pos++
                }

                text.startsWith("//", pos) || text.startsWith("/*", pos) -> {
                    pos = skipTrivia(text, pos)
                }

                c == '{' || c == '[' -> {
                    if (!started) rootObject = c == '{'
                    started = true
                    depth++
                    if (depth == 1) expectKey = true
                    pos++
                }

                c == '}' || c == ']' -> {
                    depth = maxOf(0, depth - 1)
                    if (depth == 0 && started) return schema
                    pos++
                }

                c == ',' -> {
                    if (depth == 1) expectKey = true
                    pos++
                }

                c == '"' -> {
                    val string = stringEnd(text, pos)
                    // an unclosed string is no key: the next token may still be one
                    if (depth == 1 && rootObject && expectKey && string.closed) {
                        expectKey = false
                        schemaValue(text, pos, string)?.let { schema = it.value }
                    }
                    pos = string.end
                }

                else -> {
                    // a word (a number, a literal, a stray character) is one token at depth 1 as much as a string
                    if (depth == 1) expectKey = false
                    pos++
                }
            }
        }
        return schema
    }

    /** The value of a member `"$schema"`, null for any other member. */
    private class SchemaMember(
        val value: String?,
    )

    /** The member whose key is at [keyStart]: its string value (null if it has none) when the key is `"$schema"`. */
    private fun schemaValue(
        text: String,
        keyStart: Int,
        key: StringEnd,
    ): SchemaMember? {
        if (JsonStrings.decode(text, keyStart, key.end) != "\$schema") return null
        val colon = skipTrivia(text, key.end)
        if (text.getOrNull(colon) != ':') return null
        val valueStart = skipTrivia(text, colon + 1)
        if (text.getOrNull(valueStart) != '"') return SchemaMember(null)
        val value = stringEnd(text, valueStart)
        return SchemaMember(if (value.closed) JsonStrings.decode(text, valueStart, value.end) else null)
    }

    /** The position of the next character that is no white space and starts no comment. */
    private fun skipTrivia(
        text: String,
        from: Int,
    ): Int {
        var pos = from
        while (pos < text.length) {
            when {
                text[pos].isWhitespace() -> {
                    pos++
                }

                text.startsWith("//", pos) -> {
                    pos = text.indexOf('\n', pos).let { if (it < 0) text.length else it }
                }

                text.startsWith("/*", pos) -> {
                    pos = text.indexOf("*/", pos + 2).let { if (it < 0) text.length else it + 2 }
                }

                else -> {
                    return pos
                }
            }
        }
        return pos
    }

    /** The string starting at the quote [start]: it ends at its closing quote, or at a line break unclosed. */
    private fun stringEnd(
        text: String,
        start: Int,
    ): StringEnd {
        var i = start + 1
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' -> i += if (text.getOrNull(i + 1).let { it == '\n' || it == '\r' }) 1 else 2
                c == '"' -> return StringEnd(i + 1, true)
                c == '\n' || c == '\r' -> return StringEnd(i, false)
                else -> i++
            }
        }
        return StringEnd(text.length, false)
    }

    /**
     * The `apiVersion` and `kind` of each document of a YAML [text] (at least one entry): the plain or quoted scalar
     * after the key on a line at column 0 (a block key of the root mapping), comments ignored; the last such line of a
     * document counts, as in the tree, and gives null when it holds no scalar. A quoted value comes back as written,
     * its escapes are not decoded. A leading byte order mark is skipped. Documents are split at `---` and `...` as the
     * YAML modelines count them.
     */
    fun yaml(text: String): List<Pair<String?, String?>> {
        val apiVersions = mutableListOf<String?>(null)
        val kinds = mutableListOf<String?>(null)
        var preamble = true
        var ended = false

        fun nextDocument() {
            apiVersions.add(null)
            kinds.add(null)
        }
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val line = raw.trimEnd('\r')
            val separator = line == "---" || line.startsWith("--- ") || line.startsWith("---\t")
            when {
                separator -> {
                    if (!preamble && !ended) nextDocument()
                    preamble = false
                    ended = false
                }

                line == "..." -> {
                    if (!preamble) {
                        nextDocument()
                        ended = true
                    }
                }

                line.isBlank() || line.startsWith("%") || line.trimStart().startsWith("#") -> {
                    Unit
                }

                else -> {
                    preamble = false
                    ended = false
                    val last = apiVersions.size - 1
                    if (isKey(line, "apiVersion")) apiVersions[last] = scalarAfter(line, "apiVersion")
                    if (isKey(line, "kind")) kinds[last] = scalarAfter(line, "kind")
                }
            }
        }
        return apiVersions.zip(kinds)
    }

    /** Whether [line] is the block key [key] at column 0 (`key:` and then nothing or white space). */
    private fun isKey(
        line: String,
        key: String,
    ): Boolean = line.startsWith("$key:") && line.getOrNull(key.length + 1)?.isWhitespace() != false

    /** The scalar after the key of [line] (see [isKey]), null when it holds none. */
    private fun scalarAfter(
        line: String,
        key: String,
    ): String? {
        val value = line.substring(key.length + 1).trim()
        val scalar =
            when {
                value.startsWith("\"") -> quoted(value, '"', escapes = true)
                value.startsWith("'") -> quoted(value, '\'', escapes = false)
                else -> plain(value)
            }
        return scalar?.takeIf { it.isNotEmpty() }
    }

    /**
     * A plain scalar: up to a comment, null where it starts with an indicator (block scalar, anchor, flow, tag...) or
     * is no string by the core schema.
     */
    private fun plain(value: String): String? {
        val scalar = value.substringBefore(" #").substringBefore("\t#").trim()
        // a plain 5, true or ~ is no string for the tree either
        return scalar.takeIf {
            it.isNotEmpty() && it[0] !in "|>&*[{!%@`?#" && YamlScalarKinds.plain(it) == ScalarKind.STRING
        }
    }

    /** The text between the quotes of [value] as written, empty when the quote is not closed. */
    private fun quoted(
        value: String,
        quote: Char,
        escapes: Boolean,
    ): String {
        var i = 1
        while (i < value.length) {
            val c = value[i]
            when {
                escapes && c == '\\' -> i += 2
                c != quote -> i++
                !escapes && value.getOrNull(i + 1) == quote -> i += 2
                else -> return value.substring(1, i)
            }
        }
        return ""
    }
}
