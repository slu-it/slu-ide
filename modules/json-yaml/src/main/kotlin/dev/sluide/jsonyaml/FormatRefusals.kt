package dev.sluide.jsonyaml

/** The refusals every format transform shares, in the words the user reads. */
internal object FormatRefusals {
    const val TOO_LARGE = "The result would be larger than 64 MiB."

    /** YAML nested deeper than [YamlChecks.MAX_DEPTH] levels. */
    val TOO_DEEP = "The text is nested deeper than ${YamlChecks.MAX_DEPTH} levels."

    /** "Line N has a syntax error." for the error at [offset] of [text] (N is 1-based). */
    fun syntaxError(
        text: String,
        offset: Int,
    ): FormatOutcome.Refused {
        var line = 1
        for (i in 0 until offset.coerceIn(0, text.length)) if (text[i] == '\n') line++
        return FormatOutcome.Refused("Line $line has a syntax error.")
    }

    /** The output's data differs from the input's; [verb] is the action ("Reformat", "Minify"). */
    fun wouldChange(verb: String) = FormatOutcome.Refused("$verb would change the data; nothing was changed.")
}
