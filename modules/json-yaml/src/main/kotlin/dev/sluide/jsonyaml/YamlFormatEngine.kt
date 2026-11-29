package dev.sluide.jsonyaml

/**
 * The work behind [YamlFormat]. [maxLength] is the size guard's limit and [tamper] a seam for tests, applied to the
 * built text before the re-check (a broken step).
 */
internal class YamlFormatEngine(
    private val maxLength: Int = FormatBuilder.MAX_LENGTH,
    private val tamper: (String) -> String = { it },
) {
    fun reformat(
        text: String,
        indent: FormatIndent,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean,
    ): FormatOutcome? {
        if (cancelled()) return null
        if (isBlank(text)) return FormatOutcome.Unchanged
        val scan =
            when (val result = YamlScanner.scan(text, cancelled)) {
                YamlScanResult.Cancelled -> return null
                YamlScanResult.TooDeep -> return FormatOutcome.Refused(TOO_DEEP)
                is YamlScanResult.SyntaxError -> return FormatRefusals.syntaxError(text, result.offset)
                is YamlScanResult.Ok -> result.scan
            }
        val plan = YamlReformat(scan, indent.size.coerceAtLeast(1), cancelled).run() ?: return null
        val lines = scan.lines
        val range = scope.effective(text.length)?.let { YamlScope.find(scan, it) }
        val first = range?.first ?: 0
        val last = range?.last ?: (lines.count - 1)
        if (range?.keepIndent == true) plan.moveLines(first, last, lines.indent(first) - plan.lead[first])
        val start = if (range == null) 0 else lines.start(first)
        val end = if (range == null) text.length else lines.end(last)
        var stopped = false
        val outcome =
            FormatFinish.guarded {
                val builder = FormatBuilder(maxLength)
                YamlLineWriter(text, plan, builder).write(first, last, range == null)
                FormatFinish.finish(
                    "Reformat",
                    text,
                    start,
                    end,
                    tamper(builder.toString()),
                    caret,
                    keepsData = {
                        val spliced = text.substring(0, start) + it + text.substring(end)
                        val meaning = YamlFingerprint.of(spliced, cancelled)
                        stopped = meaning === YamlFingerprint.CANCELLED
                        stopped || meaning == scan.fingerprint.meaning()
                    },
                    anchor = { anchorOf(text, start, it) },
                )
            }
        return if (stopped) null else outcome
    }

    private fun isBlank(text: String): Boolean {
        for (i in JsonLines.bomLength(text) until text.length) if (!text[i].isWhitespace()) return false
        return true
    }

    /**
     * The caret counted in significant characters from [start]; right after a character it stays right after it
     * (not on the next token, which is on another line when the whitespace in between goes).
     */
    private fun anchorOf(
        text: String,
        start: Int,
        caret: Int,
    ): CaretAnchor {
        val count = FormatCaret.nonWhitespace(text, start, caret)
        val afterCharacter =
            caret > start && !text[caret - 1].isWhitespace() && (caret == text.length || text[caret].isWhitespace())
        return if (afterCharacter) CaretAnchor(count - 1, 1) else CaretAnchor(count)
    }

    private companion object {
        const val TOO_DEEP = "The text is nested deeper than 200 levels."
    }
}
