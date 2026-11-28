package dev.sluide.jsonyaml

import java.math.BigDecimal
import java.math.BigInteger

/** The JSON checks behind the live diagnostics: the first syntax error and the warnings for valid text. */
object JsonChecks {
    /** No file gets more findings than this; the first ones by position stay. */
    internal const val MAX_FINDINGS = 1000

    /** Findings of [text] in [dialect], sorted by start, at most [MAX_FINDINGS]; [cancelled] ends it early. */
    fun check(
        text: String,
        dialect: JsonDialect,
        cancelled: () -> Boolean = { false },
    ): List<Finding> {
        val collector = Collector(text, strict = dialect != JsonDialect.JSONC)
        val parser = JsonParser(text, collector) { cancelled() || collector.findings.size >= MAX_FINDINGS }
        val bom = if (text.startsWith('\uFEFF')) 1 else 0
        if (dialect == JsonDialect.LINES) {
            var from = bom
            while (from <= text.length && collector.findings.size < MAX_FINDINGS && !parser.stopped) {
                val newline = text.indexOf('\n', from).let { if (it < 0) text.length else it }
                val lineEnd = if (newline > from && text[newline - 1] == '\r') newline - 1 else newline
                collector.parse(parser, from, lineEnd)
                from = newline + 1
            }
        } else {
            collector.parse(parser, bom, text.length)
        }
        return collector.findings.sortedBy { it.start }.take(MAX_FINDINGS)
    }

    private class Collector(
        private val text: String,
        private val strict: Boolean,
    ) : JsonHandler {
        val findings = ArrayList<Finding>()

        /** The keys seen so far per open object; created with the first key. */
        private val keys = ArrayList<HashSet<String>?>()

        fun parse(
            parser: JsonParser,
            from: Int,
            to: Int,
        ) {
            keys.clear()
            val error = parser.parse(from, to) ?: return
            findings.add(Finding(error.start, error.end, FindingSeverity.ERROR, error.message, "syntax"))
        }

        override fun comment(
            start: Int,
            end: Int,
        ) {
            if (!strict) return
            findings.add(
                Finding(
                    start,
                    end,
                    FindingSeverity.WARNING,
                    "Comments are not allowed in JSON. Rename the file to .jsonc if the tool that reads it accepts them.",
                    "comment",
                ),
            )
        }

        override fun trailingComma(
            start: Int,
            end: Int,
        ) {
            if (!strict) return
            findings.add(
                Finding(
                    start,
                    end,
                    FindingSeverity.WARNING,
                    "Trailing commas are not allowed in JSON.",
                    "trailing-comma",
                    listOf(FindingFix("Remove trailing comma", listOf(TextEdit(start, end, "")))),
                ),
            )
        }

        override fun beginObject(start: Int) {
            keys.add(null)
        }

        override fun endObject(end: Int) {
            keys.removeAt(keys.lastIndex)
        }

        override fun key(
            start: Int,
            end: Int,
        ) {
            val seen = keys.last() ?: HashSet<String>().also { keys[keys.lastIndex] = it }
            val key = JsonStrings.decode(text, start, end)
            if (seen.add(key)) return
            findings.add(
                Finding(
                    start,
                    end,
                    FindingSeverity.WARNING,
                    "Duplicate key ${quotedKey(key)}: most readers keep only the last value.",
                    "duplicate-key",
                ),
            )
        }

        override fun number(
            start: Int,
            end: Int,
        ) {
            if (!isInteger(start, end)) return
            val reads = JavaScriptReading.of(text, start, end) ?: return
            findings.add(
                Finding(
                    start,
                    end,
                    FindingSeverity.WARNING,
                    "${cut(text.substring(start, end))} is beyond 2^53: JavaScript reads it as $reads.",
                    "big-integer",
                ),
            )
        }

        private fun isInteger(
            start: Int,
            end: Int,
        ): Boolean {
            for (i in start until end) if (text[i] == '.' || text[i] == 'e' || text[i] == 'E') return false
            return true
        }
    }
}

/** What JavaScript's `JSON.parse` makes of an integer. */
private object JavaScriptReading {
    /** The number JavaScript reads for the integer `text[start, end)`, or null when it reads exactly that integer. */
    fun of(
        text: String,
        start: Int,
        end: Int,
    ): String? {
        val written = text.substring(start, end)
        val value = written.toDouble()
        if (value.isInfinite()) return "Infinity"
        if (BigDecimal(value).compareTo(BigDecimal(BigInteger(written))) == 0) return null
        return BigDecimal(value.toString()).toPlainString()
    }
}
