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
        val scan =
            when (val result = YamlScanner.scan(text, cancelled)) {
                YamlScanResult.Cancelled -> return null
                is YamlScanResult.SyntaxError -> return FormatRefusals.syntaxError(text, result.offset)
                is YamlScanResult.Ok -> result.scan
            }
        val plan = YamlReformat(scan, indent.size.coerceAtLeast(1)).run()
        return FormatFinish.guarded {
            val builder = FormatBuilder(maxLength)
            YamlLineWriter(text, plan, builder).write(0, scan.lines.count - 1, true)
            FormatFinish.finish(
                "Reformat",
                text,
                0,
                text.length,
                tamper(builder.toString()),
                caret,
                keepsData = { true },
                anchor = { CaretAnchor(FormatCaret.nonWhitespace(text, 0, it)) },
            )
        }
    }
}
