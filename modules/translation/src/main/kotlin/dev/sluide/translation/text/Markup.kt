package dev.sluide.translation.text

/** How the Translate tab reads a text: as plain prose, or with the markup of Markdown or AsciiDoc kept verbatim. */
enum class Markup {
    PLAIN,
    MARKDOWN,
    ASCIIDOC,
    ;

    /** The extension of a scratch file with this markup, without the dot. */
    val extension: String
        get() =
            when (this) {
                PLAIN -> "txt"
                MARKDOWN -> "md"
                ASCIIDOC -> "adoc"
            }

    companion object {
        /** The markup of a file with this name, by its extension (any case); anything else is plain text. */
        fun of(name: String?): Markup {
            if (name == null) return PLAIN
            val lower = name.lowercase()
            return when {
                lower.endsWith(".md") || lower.endsWith(".markdown") -> MARKDOWN
                lower.endsWith(".adoc") || lower.endsWith(".asciidoc") -> ASCIIDOC
                else -> PLAIN
            }
        }
    }
}
