package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import java.time.Duration

/** Input made to hurt: deep nesting and big files. */
class JsonFormatHostileTest {
    private val indent = FormatIndent(false, 2)

    private fun <T> timed(
        seconds: Long,
        block: () -> T,
    ): T = assertTimeoutPreemptively(Duration.ofSeconds(seconds), ThrowingSupplier { block() })

    @Test
    fun `minifies 100000 nested arrays without a stack overflow`() {
        val n = 100_000
        val text = "[ ".repeat(n) + "1" + " ]".repeat(n)
        val outcome = timed(20) { JsonFormat.minify(text, JsonDialect.STRICT, null, 0) } as FormatOutcome.Changed
        // booleans, so that a failure does not print 200 000 characters
        assertTrue(outcome.text == "[".repeat(n) + "1" + "]".repeat(n))
    }

    @Test
    fun `reformat of 100000 nested arrays is refused by the size guard quickly`() {
        val n = 100_000
        val text = "[".repeat(n) + "1" + "]".repeat(n)
        val outcome = timed(5) { JsonFormat.reformat(text, JsonDialect.STRICT, indent, null, 0) }
        assertEquals(FormatOutcome.Refused("The result would be larger than 64 MiB."), outcome)
    }

    @Test
    fun `finds the scope in 100000 nested objects without a stack overflow`() {
        val n = 100_000
        val text = "{\"a\": ".repeat(n) + "1" + "}".repeat(n)
        // the selection is the second object's brace: that object is compacted, the first one stays
        val outcome =
            timed(20) { JsonFormat.minify(text, JsonDialect.STRICT, FormatScope(6, 7), 0) } as FormatOutcome.Changed
        // booleans, so that a failure does not print 600 000 characters
        assertTrue(outcome.start == 6 && outcome.end == text.length - 1 && outcome.caret == 0)
        assertTrue(outcome.text == "{\"a\":".repeat(n - 1) + "1" + "}".repeat(n - 1))
    }

    @Test
    fun `reformats an 8 MiB array of objects in time`() {
        val item = "{\"k\":0,\"v\":\"" + "x".repeat(40) + "\"}"
        val text =
            buildString { while (length < 8 * 1024 * 1024) append(if (isEmpty()) "[" else ",").append(item) } + "]"
        val outcome =
            timed(
                10,
            ) { JsonFormat.reformat(text, JsonDialect.STRICT, indent, null, 0) } as FormatOutcome.Changed
        assertTrue(outcome.text.startsWith("[\n  {\n    \"k\": 0,\n    \"v\": \"xxxx"))
        assertTrue(outcome.text.endsWith("\"\n  }\n]"))
        assertEquals(text.length, outcome.end)
    }

    @Test
    fun `minifies an 8 MiB pretty file in time`() {
        val item = "{\n  \"k\": 0,\n  \"v\": \"" + "x".repeat(40) + "\"\n}"
        val text =
            buildString { while (length < 8 * 1024 * 1024) append(if (isEmpty()) "[" else ",\n").append(item) } + "]"
        val outcome = timed(10) { JsonFormat.minify(text, JsonDialect.STRICT, null, 0) } as FormatOutcome.Changed
        assertTrue(outcome.text.startsWith("[{\"k\":0,\"v\":\"xxxx"))
    }

    @Test
    fun `many comments in a row do not slow it down`() {
        val text = "[1 " + "/**/ ".repeat(200_000) + ", 2]"
        val outcome = timed(10) { JsonFormat.reformat(text, JsonDialect.JSONC, indent, null, 0) }
        assertTrue(outcome is FormatOutcome.Changed)
    }
}
