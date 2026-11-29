package dev.sluide.jsonschema.match

/**
 * The `# yaml-language-server: $schema=<value>` comment of a YAML text. A modeline counts only before the first
 * content of a document, that is among the blank and comment lines at the top of the text (document 0) or right
 * after a `---` line (that document). One in the top of the text applies to every document that has none of its own.
 */
internal object YamlModelines {
    private val MODELINE = Regex("^#\\s*yaml-language-server\\s*:\\s*\\\$schema\\s*=\\s*(.+?)\\s*$")

    /** The raw value of the modeline that applies to document [index] (0-based), or null. */
    fun valueFor(
        text: String,
        index: Int,
    ): String? {
        val found = mutableMapOf<Int, String>()
        var document = 0
        var content = false
        for (raw in text.lineSequence()) {
            if (document > index) break
            val line = raw.trimEnd('\r')
            val marker = line == "---" || line.startsWith("--- ") || line.startsWith("---\t")
            when {
                marker -> {
                    if (content) document++
                    content = line.drop(3).trim().let { it.isNotEmpty() && !it.startsWith("#") }
                }

                content || line.isBlank() || line.startsWith("%") || line == "..." -> {
                    Unit
                }

                line.trimStart().startsWith("#") -> {
                    modeline(line)?.let { found.putIfAbsent(document, it) }
                }

                else -> {
                    content = true
                }
            }
        }
        return found[index] ?: found[0]
    }

    private fun modeline(line: String): String? =
        MODELINE
            .matchEntire(line.trim())
            ?.groupValues
            ?.get(1)
            ?.let(::unquote)
            ?.takeIf { it.isNotEmpty() }

    private fun unquote(value: String): String =
        if (value.length >= 2 && value.first() in "\"'" && value.last() == value.first()) {
            value.substring(1, value.length - 1)
        } else {
            value
        }
}
