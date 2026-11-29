package dev.sluide.jsonschema.match

/**
 * The `# yaml-language-server: $schema=<value>` comment of a YAML text. A modeline counts only before the first
 * content of a document, that is among the blank and comment lines at the top of the text (document 0) or right
 * after a `---` line (that document). Every `---` starts a document, except one that only blank lines, comments and
 * directives precede: that one opens document 0. A `...` ends a document and what follows it is a new one, also
 * without a `---` (a `---` right after a `...` opens no further one). A modeline in the top of the text applies to
 * every document that has none of its own.
 */
internal object YamlModelines {
    private const val MARKER = "yaml-language-server"
    private val MODELINE = Regex("^#\\s*yaml-language-server\\s*:\\s*\\\$schema\\s*=\\s*(.+?)\\s*$")

    /**
     * The raw values of the modelines of documents 0..[lastDocument], by document index, in one pass over the text.
     * Use [valueFor] to read one with the rule that the top one is the default.
     */
    fun scan(
        text: String,
        lastDocument: Int,
    ): Map<Int, String> {
        val found = mutableMapOf<Int, String>()
        if (MARKER !in text) return found
        var document = 0
        var content = false
        // Nothing but blank lines, comments and directives so far: a separator then only opens document 0.
        var preamble = true
        // A `...` just ended a document: the next `---` is that document's opening, not one more.
        var ended = false
        for (raw in text.lineSequence()) {
            if (document > lastDocument) break
            val line = raw.trimEnd('\r')
            val separator = line == "---" || line.startsWith("--- ") || line.startsWith("---\t")
            when {
                separator -> {
                    if (!preamble && !ended) document++
                    preamble = false
                    ended = false
                    content = line.drop(3).trim().let { it.isNotEmpty() && !it.startsWith("#") }
                }

                line == "..." -> {
                    if (!preamble) {
                        document++
                        ended = true
                    }
                    content = false
                }

                content || line.isBlank() || line.startsWith("%") -> {
                    Unit
                }

                line.trimStart().startsWith("#") -> {
                    modeline(line)?.let { found.putIfAbsent(document, it) }
                }

                else -> {
                    content = true
                    preamble = false
                    ended = false
                }
            }
        }
        return found
    }

    /** The modeline value for document [index] out of a [scan]: its own, else the one at the top of the text. */
    fun valueFor(
        scanned: Map<Int, String>,
        index: Int,
    ): String? = scanned[index] ?: scanned[0]

    private fun modeline(line: String): String? {
        val match = MODELINE.matchEntire(line.trim()) ?: return null
        return unquote(match.groupValues[1]).takeIf { it.isNotEmpty() }
    }

    private fun unquote(value: String): String {
        val quote = value.first()
        val quoted = value.length >= 2 && (quote == '"' || quote == '\'') && value.last() == quote
        return if (quoted) value.substring(1, value.length - 1) else value
    }
}
