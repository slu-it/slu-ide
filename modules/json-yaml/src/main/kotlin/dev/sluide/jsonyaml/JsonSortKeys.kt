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
        if (!SortPlan.write(SortPlan.region(span.start, span.end, walk.roots), text, builder, cancelled)) return null
        val built = tamper(builder.toString())
        return FormatFinish.finish(
            "Sort Keys",
            text,
            span.start,
            span.end,
            built,
            caret,
            keepsData = { sameData(text.substring(span.start, span.end), it, dialect) },
            anchor = { at ->
                tracker.member?.let { ContainerPlan.anchor(it, built, at, commas = true) }
                    ?: CaretAnchor(FormatCaret.nonWhitespace(text, span.start, at))
            },
        )
    }

    /** The re-check: [result] holds the data of [input], comments and the order of keys apart. */
    private fun sameData(
        input: String,
        result: String,
        dialect: JsonDialect,
    ): Boolean {
        val expected = JsonSortCanonical.of(input, dialect) ?: return false
        return expected == JsonSortCanonical.of(result, dialect)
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
                JsonScope.Result.Whole -> null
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
            val blank = (from until to).all { text[it].isWhitespace() }
            if (!blank) {
                when (val scan = JsonScope.analyze(text, true, from, to, null, cancelled)) {
                    JsonScope.Result.Cancelled -> {
                        failed = Region.Failed(null)
                    }

                    is JsonScope.Result.SyntaxError -> {
                        failed =
                            Region.Failed(FormatRefusals.syntaxError(text, scan.offset))
                    }

                    else -> {}
                }
                if (failed != null) return@forEach false
            }
            if (selection == null || (to >= selection.start && from < selection.end)) {
                if (firstFrom < 0) firstFrom = from
                lastTo = to
                if (!blank && !walk.scan(from, to)) {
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
