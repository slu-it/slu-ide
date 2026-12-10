package dev.sluide.editors.asciidoc.editing

/** The characters of the delimiters whose blocks are verbatim: listing, literal, passthrough and comment. */
private const val VERBATIM_CHARACTERS = "-.+/"

/** A fence of exactly three backticks and an optional info string, as Asciidoctor 2.0.26 reads it. */
private val BACKTICK_FENCE = Regex("""```(?!`).*""")

/**
 * The line that closes the verbatim block that [line] (without trailing blanks) opens, or null when it opens none:
 * the delimiter itself when it is four or more of one of `-`, `.`, `+` or `/`, a bare fence for a backtick fence of
 * exactly three backticks and an optional info string. The one rule of the editing helpers (ADR 0212); the engine
 * (`DiagramMarker`), the highlighter and the outline read the same one over their own input.
 */
internal fun verbatimCloser(line: String): String? =
    when {
        line.length >= 4 && line[0] in VERBATIM_CHARACTERS && line.all { it == line[0] } -> line
        BACKTICK_FENCE.matches(line) -> "```"
        else -> null
    }
