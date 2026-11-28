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

/** The safety re-check, the size guard and cancelling. */
class JsonFormatGuardsTest {
    private val indent = FormatIndent(false, 2)

    @Test
    fun `reformat refuses when a step changes a token`() {
        val engine = JsonFormatEngine(tamper = { it.replace("1", "9") })
        assertEquals(
            FormatOutcome.Refused("Reformat would change the data; nothing was changed."),
            engine.reformat("[1,2]", JsonDialect.JSONC, indent, null, 0) { false },
        )
    }

    @Test
    fun `reformat refuses when a step drops a comment`() {
        val engine = JsonFormatEngine(tamper = { it.replace(" // c", "") })
        assertEquals(
            FormatOutcome.Refused("Reformat would change the data; nothing was changed."),
            engine.reformat("[1, // c\n2]", JsonDialect.JSONC, indent, null, 0) { false },
        )
    }

    @Test
    fun `reformat refuses when a step changes a comment`() {
        val engine = JsonFormatEngine(tamper = { it.replace("// c", "// d") })
        assertEquals(
            FormatOutcome.Refused("Reformat would change the data; nothing was changed."),
            engine.reformat("[1, // c\n2]", JsonDialect.JSONC, indent, null, 0) { false },
        )
    }

    @Test
    fun `reformat refuses when a step moves a comment past another token`() {
        val engine = JsonFormatEngine(tamper = { it.replace(" // c", "").replace("2\n}", "2 // c\n}") })
        assertEquals(
            FormatOutcome.Refused("Reformat would change the data; nothing was changed."),
            engine.reformat("{\"a\": 1, // c\n\"b\": 2}", JsonDialect.JSONC, indent, null, 0) { false },
        )
    }

    @Test
    fun `reformat accepts a comma that moves ahead of a comment`() {
        assertEquals(
            FormatOutcome.Changed(0, 12, "[\n  1, // c\n  2\n]", 0),
            JsonFormatEngine().reformat("[1 // c\n, 2]", JsonDialect.JSONC, indent, null, 0) { false },
        )
    }

    @Test
    fun `the re-check refuses a step that joins two JSON Lines records`() {
        val joined = JsonFormatEngine(tamper = { it.replace("]\n[", "][") })
        val refused = FormatOutcome.Refused("Reformat would change the data; nothing was changed.")
        assertEquals(refused, joined.reformat("[ 1 ]\n[ 2 ]", JsonDialect.LINES, indent, null, 0) { false })
        assertEquals(
            FormatOutcome.Refused("Minify would change the data; nothing was changed."),
            joined.minify("[ 1 ]\n[ 2 ]", JsonDialect.LINES, null, 0) { false },
        )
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
            JsonFormatEngine(tamper = { it.replace("1", "9") })
                .reformat("[1,2]", JsonDialect.JSONC, indent, null, 0) { false }
        } finally {
            logger.removeHandler(handler)
        }
        val record = records.single()
        val message = SimpleFormatter().formatMessage(record)
        assertEquals(Level.SEVERE, record.level)
        assertTrue("Reformat" in message, message)
        assertTrue("[1,2]" !in message && "9" !in message, message)
    }

    @Test
    fun `reformat refuses when a step ends the text early`() {
        val engine = JsonFormatEngine(tamper = { it.dropLast(3) })
        assertEquals(
            FormatOutcome.Refused("Reformat would change the data; nothing was changed."),
            engine.reformat("[1,2,3]", JsonDialect.JSONC, indent, null, 0) { false },
        )
    }

    @Test
    fun `minify refuses when a step changes a token`() {
        val engine = JsonFormatEngine(tamper = { it.replace("2", "3") })
        assertEquals(
            FormatOutcome.Refused("Minify would change the data; nothing was changed."),
            engine.minify("[1, 2]", JsonDialect.JSONC, null, 0) { false },
        )
    }

    @Test
    fun `minify refuses when a step leaves a trailing comma`() {
        val engine = JsonFormatEngine(tamper = { it.replace("]", ",]") })
        assertEquals(
            FormatOutcome.Refused("Minify would change the data; nothing was changed."),
            engine.minify("[1, 2]", JsonDialect.JSONC, null, 0) { false },
        )
    }

    @Test
    fun `the re-check also guards JSON Lines`() {
        val engine = JsonFormatEngine(tamper = { it.replace("2", "3") })
        assertEquals(
            FormatOutcome.Refused("Reformat would change the data; nothing was changed."),
            engine.reformat("[1]\n[2]", JsonDialect.LINES, indent, null, 0) { false },
        )
    }

    @Test
    fun `minify refuses when a step replaces the whole text`() {
        val engine = JsonFormatEngine(tamper = { "x" })
        assertEquals(
            FormatOutcome.Refused("Minify would change the data; nothing was changed."),
            engine.minify("[ 1 ]", JsonDialect.JSONC, null, 0) { false },
        )
    }

    @Test
    fun `the size guard refuses a result past the limit and allows one at the limit`() {
        val expected = "[\n  1\n]"
        val at = JsonFormatEngine(maxLength = expected.length)
        assertEquals(
            FormatOutcome.Changed(0, 3, expected, 0),
            at.reformat("[1]", JsonDialect.JSONC, indent, null, 0) { false },
        )
        val below = JsonFormatEngine(maxLength = expected.length - 1)
        assertEquals(
            FormatOutcome.Refused("The result would be larger than 64 MiB."),
            below.reformat("[1]", JsonDialect.JSONC, indent, null, 0) { false },
        )
    }

    @Test
    fun `the size guard also covers minify and JSON Lines`() {
        val tiny = JsonFormatEngine(maxLength = 3)
        val refused = FormatOutcome.Refused("The result would be larger than 64 MiB.")
        assertEquals(refused, tiny.minify("[ 1 , 2 ]", JsonDialect.JSONC, null, 0) { false })
        assertEquals(refused, tiny.reformat("[1,2]", JsonDialect.LINES, indent, null, 0) { false })
    }

    @Test
    fun `the limit is 64 MiB of characters`() {
        assertEquals(64 * 1024 * 1024, FormatBuilder.MAX_LENGTH)
    }

    @Test
    fun `cancelling answers null`() {
        assertNull(JsonFormat.reformat("[1]", JsonDialect.JSONC, indent, null, 0) { true })
        assertNull(JsonFormat.minify("[1]", JsonDialect.JSONC, null, 0) { true })
        assertNull(JsonFormat.reformat("[1]", JsonDialect.LINES, indent, null, 0) { true })
    }

    @ParameterizedTest
    @EnumSource(JsonDialect::class)
    fun `every poll of a big text can cancel`(dialect: JsonDialect) {
        val lines = dialect == JsonDialect.LINES
        val text = (1..3000).joinToString(if (lines) "\n" else ",", if (lines) "" else "[", if (lines) "" else "]")
        for (action in listOf("reformat", "minify")) {
            fun run(cancelled: () -> Boolean) =
                if (action == "reformat") {
                    JsonFormat.reformat(text, dialect, indent, null, 0, cancelled)
                } else {
                    JsonFormat.minify(text, dialect, null, 0, cancelled)
                }
            var polls = 0
            run {
                polls++
                false
            }
            val total = polls
            assertTrue(total > 2, "$action $dialect polled $total times")
            for (cancelAt in 1..total) {
                var n = 0
                assertNull(run { ++n == cancelAt }, "$action $dialect cancelled at poll $cancelAt of $total")
            }
        }
    }

    @Test
    fun `asks at the start and then every 1024 tokens or lines`() {
        val array = (1..3000).joinToString(",", "[", "]")
        val lines = (1..3000).joinToString("\n")
        val oneLine = (1..3000).joinToString(",", "[", "]")

        fun polls(run: (() -> Boolean) -> Unit): Int {
            var count = 0
            run {
                count++
                false
            }
            return count
        }
        // 6000 tokens: the start, then the parser, the token list and the writer each ask 5 times
        assertEquals(16, polls { JsonFormat.reformat(array, JsonDialect.JSONC, indent, null, 0, it) })
        assertEquals(11, polls { JsonFormat.minify(array, JsonDialect.JSONC, null, 0, it) })
        assertEquals(3, polls { JsonFormat.reformat(lines, JsonDialect.LINES, indent, null, 0, it) })
        assertEquals(3, polls { JsonFormat.minify(lines, JsonDialect.LINES, null, 0, it) })
        // one line of 6000 tokens: the parser and the writer ask 5 times each
        assertEquals(11, polls { JsonFormat.minify(oneLine, JsonDialect.LINES, null, 0, it) })
    }

    @Test
    fun `a long single JSON Lines line can be cancelled at every poll`() {
        val oneLine = (1..3000).joinToString(",", "[", "]")
        for (cancelAt in 1..11) {
            var n = 0
            assertNull(JsonFormat.minify(oneLine, JsonDialect.LINES, null, 0) { ++n == cancelAt }, "poll $cancelAt")
        }
    }

    @Test
    fun `a cancel in the line loop wins over an error on a later line`() {
        val text = (1..1100).joinToString("\n") { "1" } + "\n[1 2]"
        var n = 0
        // the second poll is at line 1024
        assertNull(JsonFormat.minify(text, JsonDialect.LINES, null, 0) { ++n == 2 })
    }

    @Test
    fun `a cancel while compacting a line wins over an error on the next line`() {
        val text = (1..3000).joinToString(",", "[", "]") + "\n[1 2]"
        var n = 0
        // 1 at the start, 5 in the parser of line 1, then the compact writer's first poll
        assertNull(JsonFormat.minify(text, JsonDialect.LINES, null, 0) { ++n == 7 })
    }
}
