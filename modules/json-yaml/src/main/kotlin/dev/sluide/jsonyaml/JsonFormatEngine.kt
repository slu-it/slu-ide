package dev.sluide.jsonyaml

/**
 * The work behind [JsonFormat]: validate, widen the scope, build, re-check, map the caret. [maxLength] is the size
 * guard's limit and [tamper] a seam for tests, applied to the built text before the re-check (a broken step).
 */
internal class JsonFormatEngine(
    private val maxLength: Int = FormatBuilder.MAX_LENGTH,
    private val tamper: (String) -> String = { it },
) {
    private enum class Action(
        val verb: String,
    ) {
        REFORMAT("Reformat"),
        MINIFY("Minify"),
    }

    /** What a transform needs besides the text. */
    private class Request(
        val action: Action,
        val text: String,
        val indent: FormatIndent?,
        val selection: FormatScope?,
        val caret: Int,
        val cancelled: () -> Boolean,
    )

    fun reformat(
        text: String,
        dialect: JsonDialect,
        indent: FormatIndent,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean,
    ) = run(Request(Action.REFORMAT, text, indent, scope.effective(text.length), caret, cancelled), dialect)

    fun minify(
        text: String,
        dialect: JsonDialect,
        scope: FormatScope?,
        caret: Int,
        cancelled: () -> Boolean,
    ) = run(Request(Action.MINIFY, text, null, scope.effective(text.length), caret, cancelled), dialect)

    private fun run(
        request: Request,
        dialect: JsonDialect,
    ): FormatOutcome? {
        if (request.cancelled()) return null
        if (isBlank(request.text)) return FormatOutcome.Unchanged
        return FormatFinish.guarded {
            if (dialect == JsonDialect.LINES) lines(request) else document(request, dialect == JsonDialect.STRICT)
        }
    }

    private fun isBlank(text: String): Boolean {
        for (i in JsonLines.bomLength(text) until text.length) if (!text[i].isWhitespace()) return false
        return true
    }

    private fun document(
        request: Request,
        strict: Boolean,
    ): FormatOutcome? {
        val text = request.text
        val bom = JsonLines.bomLength(text)
        val span =
            when (val scan = JsonScope.analyze(text, strict, bom, text.length, request.selection, request.cancelled)) {
                JsonScope.Result.Cancelled -> return null
                is JsonScope.Result.SyntaxError -> return FormatRefusals.syntaxError(text, scan.offset)
                is JsonScope.Result.Span -> scan
                JsonScope.Result.Whole -> null
            }
        val start = span?.start ?: 0
        val end = span?.end ?: text.length
        val builder = FormatBuilder(maxLength)
        val from = span?.start ?: bom
        if (request.action == Action.REFORMAT) {
            val indent = checkNotNull(request.indent)
            val unit = if (indent.useTabs) "\t" else " ".repeat(indent.size.coerceAtLeast(0))
            val base = if (span == null) "" else leadingWhitespace(text, from)
            val list = JsonTokenList(text, from, end, request.cancelled)
            if (list.stopped) return null
            val written =
                JsonReformat(text, list, builder, unit, base, lineBreakOf(text), request.cancelled).write()
            if (!written) return null
        } else if (!JsonCompact(text, builder, false, request.cancelled).write(from, end)) {
            return null
        }
        if (span == null && builder.length > 0 && endsWithLineBreak(text)) builder.append(lineBreakOf(text))
        val body = builder.toString()
        val built = if (span == null && bom > 0) text.substring(0, bom) + body else body
        return finish(request, start, end, built, lines = false)
    }

    /** JSON Lines: each non-blank line of the touched lines on its own; blank lines and line breaks stay. */
    private fun lines(request: Request): FormatOutcome? =
        when (val result = linesPass(request, request.selection)) {
            LinesPass.Cancelled -> null
            is LinesPass.Failed -> FormatRefusals.syntaxError(request.text, result.offset)
            LinesPass.Untouched -> FormatOutcome.Unchanged
            is LinesPass.Built -> finish(request, result.start, result.end, result.text, lines = true)
        }

    private sealed interface LinesPass {
        data object Cancelled : LinesPass

        data object Untouched : LinesPass

        class Failed(
            val offset: Int,
        ) : LinesPass

        class Built(
            val start: Int,
            val end: Int,
            val text: String,
        ) : LinesPass
    }

    private fun linesPass(
        request: Request,
        selection: FormatScope?,
    ): LinesPass {
        val text = request.text
        val builder = FormatBuilder(maxLength)
        val compact = JsonCompact(text, builder, request.action == Action.REFORMAT, request.cancelled)
        var failure: LinesPass? = null
        var firstFrom = -1
        var previousTo = 0
        JsonLines.forEach(text) { from, to, line ->
            if (line % CANCEL_INTERVAL == CANCEL_INTERVAL - 1 && request.cancelled()) {
                failure = LinesPass.Cancelled
                return@forEach false
            }
            val blank = (from until to).all { text[it].isWhitespace() }
            if (!blank) {
                when (val scan = JsonScope.analyze(text, true, from, to, null, request.cancelled)) {
                    JsonScope.Result.Cancelled -> {
                        failure = LinesPass.Cancelled
                    }

                    is JsonScope.Result.SyntaxError -> {
                        failure = LinesPass.Failed(scan.offset)
                    }

                    else -> {}
                }
                if (failure != null) return@forEach false
            }
            if (selection == null || (to >= selection.start && from < selection.end)) {
                if (firstFrom < 0) {
                    firstFrom = from
                    if (selection == null) builder.append(text, 0, from)
                } else {
                    builder.append(text, previousTo, from)
                }
                if (blank) {
                    builder.append(text, from, to)
                } else if (!compact.write(from, to)) {
                    failure = LinesPass.Cancelled
                    return@forEach false
                }
                previousTo = to
            }
            true
        }
        failure?.let { return it }
        if (firstFrom < 0) return LinesPass.Untouched
        if (selection != null) return LinesPass.Built(firstFrom, previousTo, builder.toString())
        builder.append(text, previousTo, text.length)
        return LinesPass.Built(0, text.length, builder.toString())
    }

    /** The common end ([FormatFinish.finish]) with this transform's re-check and caret anchor. */
    private fun finish(
        request: Request,
        start: Int,
        end: Int,
        built: String,
        lines: Boolean,
    ): FormatOutcome {
        val text = request.text
        val minify = request.action == Action.MINIFY
        return FormatFinish.finish(
            request.action.verb,
            text,
            start,
            end,
            tamper(built),
            request.caret,
            keepsData = { keepsData(minify, lines, text, start, end, it) },
            anchor = {
                val mode = if (minify) JsonTokenReader.Mode.MINIFIED else JsonTokenReader.Mode.ALL
                JsonTokenReader.anchorOf(text, start, it, mode)
            },
        )
    }

    /**
     * The re-check: [result] has the input's significant tokens (Minify's input without comments and trailing commas),
     * Reformat also the tokens and comments in the same order, commas apart, and JSON Lines the same line breaks, so
     * that no two records are joined.
     */
    private fun keepsData(
        minify: Boolean,
        lines: Boolean,
        text: String,
        start: Int,
        end: Int,
        result: String,
    ): Boolean {
        val inputMode = if (minify) JsonTokenReader.Mode.MINIFIED else JsonTokenReader.Mode.SIGNIFICANT
        val tokens = JsonTokenReader.Mode.SIGNIFICANT
        if (!JsonTokenReader(text, start, end, inputMode).sameAs(JsonTokenReader(result, 0, result.length, tokens))) {
            return false
        }
        if (lines && lineBreaks(text, start, end) != lineBreaks(result, 0, result.length)) return false
        if (minify) return true
        val merged = JsonTokenReader.Mode.ALL_WITHOUT_COMMAS
        return JsonTokenReader(text, start, end, merged).sameAs(JsonTokenReader(result, 0, result.length, merged))
    }

    private fun lineBreaks(
        text: String,
        from: Int,
        to: Int,
    ): Int {
        var count = 0
        for (i in from until to) if (text[i] == '\n') count++
        return count
    }

    /** The leading space and tabs of the line that holds [offset], up to the first other character. */
    private fun leadingWhitespace(
        text: String,
        offset: Int,
    ): String {
        val lineStart = text.lastIndexOf('\n', offset - 1) + 1
        var p = lineStart
        while (p < offset && (text[p] == ' ' || text[p] == '\t')) p++
        return text.substring(lineStart, p)
    }

    private fun lineBreakOf(text: String) = if (text.contains("\r\n")) "\r\n" else "\n"

    /** Whether the whitespace at the end of [text] holds a line break. */
    private fun endsWithLineBreak(text: String): Boolean {
        var p = text.length - 1
        while (p >= 0 && text[p].isWhitespace()) {
            if (text[p] == '\n' || text[p] == '\r') return true
            p--
        }
        return false
    }

    private companion object {
        const val CANCEL_INTERVAL = 1024
    }
}
