package dev.sluide.jsonyaml

/**
 * The work behind [SortKeys.json]: check the text, widen the scope, plan the moved members, write the result.
 * [maxLength] is the size guard's limit and [tamper] a seam for tests, applied to the built text before the re-check.
 */
internal class JsonSortKeys(
    private val maxLength: Int = FormatBuilder.MAX_LENGTH,
    private val tamper: (String) -> String = { it },
) {
    fun sort(
        text: String,
        dialect: JsonDialect,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean,
    ): FormatOutcome? = FormatFinish.guarded { build(text, dialect, scope, caret, cancelled) }

    private fun build(
        text: String,
        dialect: JsonDialect,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean,
    ): FormatOutcome? {
        if (cancelled()) return null
        val selection = scope.effective(text.length)
        val tracker = CaretTracker(caret.coerceIn(0, text.length))
        val walk = JsonSortWalk(text, tracker, cancelled)
        val region =
            if (dialect == JsonDialect.LINES) {
                linesRegion(text, selection, walk, cancelled)
            } else {
                documentRegion(text, dialect == JsonDialect.STRICT, selection, walk, cancelled)
            }
        if (region is Region.Failed) return region.outcome
        val span = region as Region.Span
        val builder = FormatBuilder(maxLength)
        if (!SortPlan.write(
                SortPlan.region(span.start, span.end, walk.roots),
                text,
                builder,
                tracker,
                cancelled,
            )
        ) {
            return null
        }
        val built = tamper(builder.toString())
        val anchor = { at: Int -> ContainerPlan.anchor(tracker, built, text, span.start, at) }
        // Unchanged needs no re-check: ask the common end first, without one
        val probe = FormatFinish.finish("Sort Keys", text, span.start, span.end, built, caret, { true }, anchor)
        if (probe == FormatOutcome.Unchanged) return probe
        val input = JsonSortCanonical.of(text.substring(span.start, span.end), dialect, cancelled)
        val output = JsonSortCanonical.of(built, dialect, cancelled)
        if (input.stopped || output.stopped) return null
        // JsonScope parsed the input, so its fingerprint exists; the guard keeps two unparsable texts from matching
        val keepsData = { _: String -> input.hash != null && output.hash == input.hash }
        return FormatFinish.finish("Sort Keys", text, span.start, span.end, built, caret, keepsData, anchor)
    }

    private sealed interface Region {
        class Span(
            val start: Int,
            val end: Int,
        ) : Region

        class Failed(
            val outcome: FormatOutcome?,
        ) : Region
    }

    private fun documentRegion(
        text: String,
        strict: Boolean,
        selection: FormatScope?,
        walk: JsonSortWalk,
        cancelled: () -> Boolean,
    ): Region {
        val bom = JsonLines.bomLength(text)
        val scan = JsonScope.analyze(text, strict, bom, text.length, selection, cancelled)
        val span =
            when (scan) {
                JsonScope.Result.Cancelled -> return Region.Failed(null)
                is JsonScope.Result.SyntaxError -> return Region.Failed(FormatRefusals.syntaxError(text, scan.offset))
                is JsonScope.Result.Span -> scan
                else -> null
            }
        val start = span?.start ?: 0
        val end = span?.end ?: text.length
        if (!walk.scan(span?.start ?: bom, end)) return Region.Failed(null)
        return Region.Span(start, end)
    }

    /** JSON Lines: each line is checked on its own; the touched lines (all without a selection) are planned. */
    private fun linesRegion(
        text: String,
        selection: FormatScope?,
        walk: JsonSortWalk,
        cancelled: () -> Boolean,
    ): Region {
        var failed: Region.Failed? = null
        var firstFrom = -1
        var lastTo = 0
        JsonLines.forEach(text) { from, to, line ->
            if (line % CANCEL_INTERVAL == CANCEL_INTERVAL - 1 && cancelled()) {
                failed = Region.Failed(null)
                return@forEach false
            }
            when (val scan = JsonScope.analyze(text, true, from, to, null, cancelled)) {
                JsonScope.Result.Cancelled -> {
                    failed = Region.Failed(null)
                }

                is JsonScope.Result.SyntaxError -> {
                    failed = Region.Failed(FormatRefusals.syntaxError(text, scan.offset))
                }

                else -> {}
            }
            if (failed != null) return@forEach false
            if (selection == null || (to >= selection.start && from < selection.end)) {
                if (firstFrom < 0) firstFrom = from
                lastTo = to
                if (!walk.scan(from, to)) {
                    failed = Region.Failed(null)
                    return@forEach false
                }
            }
            true
        }
        failed?.let { return it }
        if (selection == null) return Region.Span(0, text.length)
        if (firstFrom < 0) return Region.Failed(FormatOutcome.Unchanged)
        return Region.Span(firstFrom, lastTo)
    }

    private companion object {
        const val CANCEL_INTERVAL = 1024
    }
}
