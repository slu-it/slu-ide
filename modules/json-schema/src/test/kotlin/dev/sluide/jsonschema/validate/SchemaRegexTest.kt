package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/** `pattern` evaluated with a time bound: hostile patterns, skipped patterns and normal ones. */
class SchemaRegexTest {
    @TempDir
    lateinit var cache: Path

    private val timeouts = AtomicInteger()

    private fun regex(
        pattern: String,
        budgetMillis: Long = 200,
    ) = BoundedRegex(budgetMillis) { timeouts.incrementAndGet() }.getRegularExpression(pattern)

    private fun findings(
        schema: String,
        text: String,
    ): List<SchemaFinding> = SchemaFixtures.jsonFindings(cache, schema, text)

    @Test
    fun `a pattern that would take minutes is skipped and the rest of the schema still checks`() {
        val schema = """{"properties":{"a":{"pattern":"^(.*a){25}${'$'}"},"b":{"type":"integer"}}}"""
        val text = """{"a": "${"a".repeat(29)}b", "b": "x"}"""

        val found =
            assertTimeoutPreemptively(Duration.ofSeconds(2), ThrowingSupplier { findings(schema, text) })

        assertEquals(listOf("type"), found.map { it.keyword })
    }

    @Test
    fun `a skipped pattern is logged once`() {
        val lines = mutableListOf<String>()
        val once = BoundedRegex.OnceLog { lines += it }

        once.timedOut()
        once.timedOut()

        assertEquals(listOf(BoundedRegex.OnceLog.MESSAGE), lines)
    }

    @Test
    fun `the process log gets one warning for a skipped pattern, whatever the schema and however often`() {
        val records = mutableListOf<LogRecord>()
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    records += record
                }

                override fun flush() = Unit

                override fun close() = Unit
            }
        val logger = Logger.getLogger(BoundedRegex::class.java.name)
        logger.addHandler(handler)
        BoundedRegex.once.reset()
        try {
            val schema = """{"properties":{"a":{"pattern":"^(.*a){25}${'$'}"}}}"""
            val text = """{"a": "${"a".repeat(29)}b"}"""

            findings(schema, text)
            findings(schema, text)
        } finally {
            logger.removeHandler(handler)
        }

        assertEquals(listOf(BoundedRegex.OnceLog.MESSAGE), records.map { it.message })
        assertEquals(listOf(Level.WARNING), records.map { it.level })
    }

    @Test
    fun `a pattern is evaluated as a search, anywhere in the text`() {
        assertTrue(regex("b+").matches("aabbaa"))
        assertFalse(regex("^b+").matches("aabbaa"))
    }

    @Test
    fun `a pattern that runs out of time passes and is told once for each pattern`() {
        val hostile = regex("^(.*a){25}$", budgetMillis = 50)
        val input = "a".repeat(40) + "b"

        assertTrue(hostile.matches(input))
        assertTrue(hostile.matches(input))
        assertTrue(hostile.matches("short"))

        assertEquals(1, timeouts.get())
    }

    @Test
    fun `another pattern of the same factory is still evaluated after one was skipped`() {
        val factory = BoundedRegex(50) { timeouts.incrementAndGet() }
        val hostile = factory.getRegularExpression("^(.*a){25}$")
        val plain = factory.getRegularExpression("^x$")

        assertTrue(hostile.matches("a".repeat(40) + "b"))

        assertFalse(plain.matches("y"))
        assertTrue(plain.matches("x"))
    }

    @Test
    fun `the clock is read only every 4096 characters, so a short match is never cut`() {
        val expired = regex("^a*${'$'}", budgetMillis = 0)

        assertFalse(expired.matches("aaab"))
        assertTrue(expired.matches("a".repeat(10_000) + "b"))
        assertEquals(1, timeouts.get())
    }

    @Test
    fun `a long match inside its budget gives the real answer`() {
        val roomy = regex("^a*${'$'}", budgetMillis = 60_000)

        assertFalse(roomy.matches("a".repeat(20_000) + "b"))
        assertTrue(roomy.matches("a".repeat(20_000)))
        assertEquals(0, timeouts.get())
    }

    @Test
    fun `the text a match sees has the text's length, characters and parts`() {
        val text = BoundedRegex.Deadline("abcdef", System.nanoTime() + 60_000_000_000L)

        assertEquals(6, text.length)
        assertEquals('c', text[2])
        assertEquals("bcd", text.subSequence(1, 4).toString())
        assertEquals("abcdef", text.toString())
        assertEquals(3, text.subSequence(1, 4).length)
    }

    @Test
    fun `a part of the text runs against the same deadline`() {
        val expired = BoundedRegex.Deadline("a".repeat(10_000), System.nanoTime() - 1)
        val part = expired.subSequence(0, 9_000)

        var failure: Throwable? = null
        try {
            for (index in 0 until part.length) part[index]
        } catch (thrown: BoundedRegex.Timeout) {
            failure = thrown
        }

        assertTrue(failure is BoundedRegex.Timeout)
    }

    @Test
    fun `a pattern the JDK cannot compile is skipped, not a failure`() {
        assertTrue(regex("(").matches("anything"))
        assertEquals(0, timeouts.get())
    }

    @Test
    fun `a schema with such a pattern still reports its other findings`() {
        val found = findings("""{"properties":{"a":{"pattern":"("},"b":{"type":"string"}}}""", """{"a": "x", "b": 1}""")

        assertEquals(listOf("type"), found.map { it.keyword })
    }
}
