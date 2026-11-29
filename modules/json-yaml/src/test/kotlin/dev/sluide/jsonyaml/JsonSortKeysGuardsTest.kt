package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.util.Collections
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.logging.SimpleFormatter

/** The safety re-check, the size guard and cancelling of JSON Sort Keys. */
class JsonSortKeysGuardsTest {
    private val refused = FormatOutcome.Refused("Sort Keys would change the data; nothing was changed.")

    private fun sort(
        text: String,
        tamper: (String) -> String,
        dialect: JsonDialect = JsonDialect.JSONC,
        scope: FormatScope? = null,
    ) = JsonSortKeys(tamper = tamper).sort(text, dialect, scope, 0) { false }

    @Test
    fun `refuses when a step changes a value`() {
        assertEquals(refused, sort("""{"b": 1, "a": 2}""", { it.replace("1", "9") }))
    }

    @Test
    fun `refuses when a step swaps two duplicate keys`() {
        assertEquals(refused, sort("""{"b": 1, "a": 1, "a": 2}""", { """{"a": 2, "a": 1, "b": 1}""" }))
    }

    @Test
    fun `refuses when a step swaps two values between the keys`() {
        assertEquals(refused, sort("""{"b": 1, "a": 2}""", { """{"a": 1, "b": 2}""" }))
    }

    @Test
    fun `refuses when a step turns a number into a string`() {
        assertEquals(refused, sort("""{"b": 1, "a": 2}""", { it.replace("1", "\"1\"") }))
    }

    @Test
    fun `refuses when a step drops a member`() {
        assertEquals(refused, sort("""{"b": 1, "a": 2, "c": [1]}""", { it.replace(", \"c\": [1]", "") }))
    }

    @Test
    fun `refuses when a step ends the text early`() {
        assertEquals(refused, sort("""{"b": 1, "a": 2}""", { it.dropLast(1) }))
    }

    @Test
    fun `refuses when a step moves a member into another container`() {
        assertEquals(refused, sort("""[{"d": 1, "c": 2}, {"a": 2}]""", { """[{"c": 2}, {"d": 1, "a": 2}]""" }))
    }

    @Test
    fun `refuses in JSON Lines when a step changes a record`() {
        assertEquals(refused, sort("{\"b\":1,\"a\":2}\n{\"d\":1,\"c\":2}", { it.replace("2", "3") }, JsonDialect.LINES))
    }

    @Test
    fun `refuses in JSON Lines when a step joins two records`() {
        assertEquals(refused, sort("{\"b\":1,\"a\":2}\n[1]", { it.replace("}\n[", "}[") }, JsonDialect.LINES))
    }

    @Test
    fun `refuses a sorted selection when a step changes it`() {
        val text = """{"b": {"y": 1, "x": 2}, "a": 0}"""
        val scope = FormatScope(text.indexOf("\"y\""), text.indexOf("\"x\"") + 3)
        assertEquals(refused, sort(text, { it.replace("2", "7") }, scope = scope))
    }

    @Test
    fun `accepts a step that only reorders keys`() {
        val outcome = sort("""{"b": 1, "c": 3, "a": 2}""", { """{"c": 3, "b": 1, "a": 2}""" })
        assertEquals(FormatOutcome.Changed(0, 24, """{"c": 3, "b": 1, "a": 2}""", 0), outcome)
    }

    @Test
    fun `a re-check mismatch logs one error without the text`() {
        val logger = Logger.getLogger("dev.sluide.jsonyaml.FormatFinish")
        val records = Collections.synchronizedList(mutableListOf<LogRecord>())
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    records += record
                }

                override fun flush() {}

                override fun close() {}
            }
        logger.addHandler(handler)
        try {
            sort("""{"b": 1, "a": 2}""", { it.replace("1", "9") })
        } finally {
            logger.removeHandler(handler)
        }
        val record = records.single()
        val message = SimpleFormatter().formatMessage(record)
        assertEquals(Level.SEVERE, record.level)
        assertTrue("Sort Keys" in message, message)
        assertTrue("\"b\"" !in message && "9" !in message, message)
    }

    @Test
    fun `the size guard refuses a result past the limit and allows one at the limit`() {
        val text = """{"b": 1, "a": 2}"""
        val tooLarge = FormatOutcome.Refused("The result would be larger than 64 MiB.")
        assertEquals(
            FormatOutcome.Changed(0, text.length, """{"a": 2, "b": 1}""", 0),
            JsonSortKeys(maxLength = text.length).sort(text, JsonDialect.JSONC, null, 0) { false },
        )
        assertEquals(
            tooLarge,
            JsonSortKeys(maxLength = text.length - 1).sort(text, JsonDialect.JSONC, null, 0) { false },
        )
    }

    @Test
    fun `the size guard also covers JSON Lines and a selection`() {
        val tooLarge = FormatOutcome.Refused("The result would be larger than 64 MiB.")
        val lines = "{\"b\":1,\"a\":2}\n{\"d\":1,\"c\":2}"
        assertEquals(tooLarge, JsonSortKeys(maxLength = 5).sort(lines, JsonDialect.LINES, null, 0) { false })
        val text = """{"b": {"y": 1, "x": 2}, "a": 0}"""
        val scope = FormatScope(text.indexOf("\"y\""), text.indexOf("\"x\"") + 3)
        assertEquals(tooLarge, JsonSortKeys(maxLength = 5).sort(text, JsonDialect.JSONC, scope, 0) { false })
    }

    @Test
    fun `cancelling answers null`() {
        for (dialect in JsonDialect.entries) {
            assertNull(SortKeys.json("""{"b": 1, "a": 2}""", dialect, null, 0) { true }, "$dialect")
        }
    }

    @ParameterizedTest
    @EnumSource(JsonDialect::class)
    fun `every poll of a big text can cancel`(dialect: JsonDialect) {
        val record = """{"b":1,"a":2}"""
        val text =
            if (dialect == JsonDialect.LINES) {
                List(3000) { record }.joinToString("\n")
            } else {
                List(1500) { record }.joinToString(",", "[", "]")
            }
        var polls = 0
        SortKeys.json(text, dialect, null, 0) {
            polls++
            false
        }
        val total = polls
        assertTrue(total > 4, "$dialect polled $total times")
        for (cancelAt in 1..total) {
            var n = 0
            assertNull(
                SortKeys.json(text, dialect, null, 0) { ++n == cancelAt },
                "$dialect cancelled at poll $cancelAt of $total",
            )
        }
    }

    @Test
    fun `the re-check reads past 1024 tokens`() {
        val text = (1..3000).joinToString(",", "[", "]") { """{"b": $it, "a": 0}""" }
        assertEquals(refused, sort(text, { it.dropLast(2) + "7]" }))
        assertEquals(refused, sort(text, { it.replace("\"b\": 2999}", "\"b\": 2998}") }))
    }

    @Test
    fun `a long single JSON Lines line can be cancelled at every poll`() {
        val text = (1..3000).joinToString(",", "[", "]") { """{"b": $it, "a": 0}""" }
        var polls = 0
        SortKeys.json(text, JsonDialect.LINES, null, 0) {
            polls++
            false
        }
        val total = polls
        assertTrue(total > 8, "$total polls")
        for (cancelAt in 1..total) {
            var n = 0
            assertNull(SortKeys.json(text, JsonDialect.LINES, null, 0) { ++n == cancelAt }, "poll $cancelAt of $total")
        }
    }

    @Test
    fun `a cancel in the line loop wins over an error on a later line`() {
        val text = (1..1100).joinToString("\n") { "1" } + "\n[1 2]"
        var n = 0
        // the second poll is at line 1024
        assertNull(SortKeys.json(text, JsonDialect.LINES, null, 0) { ++n == 2 })
    }

    @Test
    fun `a cancel while walking a line wins over an error on the next line`() {
        val first = (1..3000).joinToString(",", "[", "]") { """{"b": $it, "a": 0}""" }
        val text = first + "\n[1 2]"
        var polls = 0
        SortKeys.json(first, JsonDialect.LINES, null, 0) {
            polls++
            false
        }
        // the start, then the check and the walk of the first line; the writer's polls come after the second line's error
        assertTrue(polls > 50, "$polls polls")
        for (cancelAt in 1..50) {
            var n = 0
            assertNull(SortKeys.json(text, JsonDialect.LINES, null, 0) { ++n == cancelAt }, "poll $cancelAt")
        }
    }

    @Test
    fun `the re-check can be cancelled`() {
        val text = (1..3000).joinToString(",", "[", "]") { """{"b": $it, "a": 0}""" }
        var built = false
        val outcome =
            JsonSortKeys(tamper = {
                built = true
                it
            }).sort(text, JsonDialect.JSONC, null, 0) { built }
        assertNull(outcome)
    }

    @Test
    fun `a cancel in the line loop wins over an error on a later line with a selection`() {
        val text = (1..1100).joinToString("\n") { "1" } + "\n[1 2]"
        var n = 0
        assertNull(SortKeys.json(text, JsonDialect.LINES, FormatScope(0, 1), 0) { ++n == 2 })
    }

    @Test
    fun `a sorted selection inside a bigger text is unchanged without a re-check`() {
        val sorted = (1..3000).joinToString(",", "{", "}") { "\"k%04d\":0".format(it) }
        val text = "[0, $sorted]"
        val at = text.indexOf("\"k0100\"")
        var built = false
        val outcome =
            JsonSortKeys(tamper = {
                built = true
                it
            }).sort(text, JsonDialect.JSONC, FormatScope(at, at + 3), 0) { built }
        assertEquals(FormatOutcome.Unchanged, outcome)
    }

    @Test
    fun `a cancel in the line loop wins over an error on the very next line`() {
        val text = (1..1024).joinToString("\n") { "1" } + "\n[1 2]"
        var n = 0
        assertNull(SortKeys.json(text, JsonDialect.LINES, FormatScope(0, 1), 0) { ++n == 2 })
    }
}
