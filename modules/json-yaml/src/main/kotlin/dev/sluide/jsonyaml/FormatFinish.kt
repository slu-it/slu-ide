package dev.sluide.jsonyaml

private val log = System.getLogger(FormatFinish::class.java.name)

/**
 * What every format transform (JSON Reformat and Minify, YAML Reformat, Sort Keys) does after it has built its result,
 * and how it turns the size guard into a refusal. A new transform:
 * 1. builds the result into a [FormatBuilder] inside [guarded], so that a result past the limit becomes
 *    `Refused(`[FormatRefusals.TOO_LARGE]`)` while it is built;
 * 2. calls [finish] with the replaced range `[start, end)` of the input, the built text as `result`, the caret, its
 *    re-check (true when the result still holds the input's data) and its caret [CaretAnchor]. The anchor counts
 *    significant characters in the result, not in the input: a transform that moves text (Sort Keys) gives the
 *    caret's position in the new order;
 * 3. returns that outcome: `Unchanged` when the result equals the input slice, a refusal (logged without any content)
 *    when the re-check fails, else `Changed` with the caret placed in the new text.
 */
internal object FormatFinish {
    /** Runs [build]; a [FormatBuilder.TooLarge] inside it becomes the size refusal. */
    fun guarded(build: () -> FormatOutcome?): FormatOutcome? =
        try {
            build()
        } catch (_: FormatBuilder.TooLarge) {
            FormatOutcome.Refused(FormatRefusals.TOO_LARGE)
        }

    /**
     * The outcome for [result] replacing `[start, end)` of [text]. [verb] names the action in the refusal ("Reformat",
     * "Minify", "Sort Keys"). [keepsData] gets [result] and says whether it has the input's data; it is not asked when
     * the result equals the input. [caret] (clamped to [text]) is placed by [anchor], see [FormatCaret.after].
     */
    fun finish(
        verb: String,
        text: String,
        start: Int,
        end: Int,
        result: String,
        caret: Int,
        keepsData: (String) -> Boolean,
        anchor: (caret: Int) -> CaretAnchor,
    ): FormatOutcome {
        if (result.length == end - start && text.regionMatches(start, result, 0, result.length)) {
            return FormatOutcome.Unchanged
        }
        if (!keepsData(result)) {
            log.log(System.Logger.Level.ERROR, "$verb: the result's data differs from the input's; nothing was changed")
            return FormatRefusals.wouldChange(verb)
        }
        return FormatOutcome.Changed(
            start,
            end,
            result,
            FormatCaret.after(start, end, result, caret.coerceIn(0, text.length), anchor),
        )
    }
}
