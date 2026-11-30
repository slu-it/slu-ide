package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonschema.SchemaValidation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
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
    fun `a match that runs out of its budget is counted once`() {
        val expired = regex("^a*${'$'}", budgetMillis = 0)

        assertTrue(expired.matches("a".repeat(10_000) + "b"))
        assertEquals(1, timeouts.get())
    }

    @Test
    fun `a long match inside its budget is not counted`() {
        val roomy = regex("^a*${'$'}", budgetMillis = 60_000)

        roomy.matches("a".repeat(20_000) + "b")
        assertEquals(0, timeouts.get())
    }

    /** [count] strings that `^(.*a){25}$` fails on; each match takes about 25 ms here with 21 `a`s, 1.5 ms with 17. */
    private fun slowStrings(
        count: Int,
        a: Int = 21,
    ) = "[" + (1..count).joinToString(",") { "\"${"a".repeat(a)}b\"" } + "]"

    private val slowItems = """{"items":{"pattern":"^(.*a){25}${'$'}"}}"""

    @Test
    fun `a slow pattern over many strings is cancelled within a moment`() {
        val store = SchemaFixtures.fakeStore(cache, mapOf("s.json" to slowItems))
        val doc = SchemaFixtures.json(slowStrings(300))
        val started = System.nanoTime()

        val found =
            SchemaValidation.validate(store, SchemaFixtures.fakeRef("s.json"), doc, {
                System.nanoTime() - started > 100_000_000L
            }, ValidationLimits())

        assertNull(found)
        assertTrue(
            (System.nanoTime() - started) / 1_000_000 < 1500,
            "took ${(System.nanoTime() - started) / 1_000_000} ms",
        )
    }

    @Test
    fun `the patterns of one validation share a budget, then every pattern passes`() {
        val store = SchemaFixtures.fakeStore(cache, mapOf("s.json" to slowItems))
        // Short enough that the first match ends within the budget on runners many times slower than the sandbox, long
        // enough that 300 matches never do: 21 `a`s made the first match alone outlast it on CI.
        val doc = SchemaFixtures.json(slowStrings(300, a = 17))
        val started = System.nanoTime()

        val found =
            SchemaValidation.validate(store, SchemaFixtures.fakeRef("s.json"), doc, {
                false
            }, ValidationLimits(patternBudgetMillis = 100))!!

        assertTrue(
            (System.nanoTime() - started) / 1_000_000 < 1500,
            "took ${(System.nanoTime() - started) / 1_000_000} ms",
        )
        assertTrue(found.size in 1..299, "findings: ${found.size}")
    }

    @Test
    fun `a cancel in the middle of a match does not skip the pattern for later runs`() {
        val factory = BoundedRegex(200) { timeouts.incrementAndGet() }
        val regex = factory.getRegularExpression("^(.*a){25}$")

        val during = PatternRun.around(PatternRun({ true }, 1000)) { regex.matches("a".repeat(40) + "b") }
        val after = regex.matches("short")

        assertTrue(during)
        assertFalse(after)
        assertEquals(0, timeouts.get())
    }

    @Test
    fun `a match ends with the budget of the run even when the pattern would be given far more`() {
        val regex = BoundedRegex(10_000) { timeouts.incrementAndGet() }.getRegularExpression("^(.*a){25}$")
        val started = System.nanoTime()

        PatternRun.around(PatternRun({ false }, 40)) { regex.matches("a".repeat(40) + "b") }

        assertTrue((System.nanoTime() - started) / 1_000_000 < 3000)
        assertEquals(0, timeouts.get())
    }

    @Test
    fun `a cancel that comes in the middle of a match ends it and does not skip the pattern`() {
        val regex = BoundedRegex(10_000) { timeouts.incrementAndGet() }.getRegularExpression("^(.*a){25}$")
        val started = System.nanoTime()

        val during =
            PatternRun.around(PatternRun({ System.nanoTime() - started > 40_000_000L }, 60_000)) {
                regex.matches("a".repeat(40) + "b")
            }

        assertTrue(during)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 3000)
        assertFalse(regex.matches("short"))
        assertEquals(0, timeouts.get())
    }

    @Test
    fun `a run with no budget at all is over, one with a little left is not`() {
        assertTrue(PatternRun({ false }, 0).exhausted())
        val run = PatternRun({ false }, 1)
        assertFalse(run.exhausted())
        run.spend(999_999)
        assertFalse(run.exhausted())
        run.spend(1)
        assertTrue(run.exhausted())
        assertTrue(run.over())
        assertTrue(PatternRun({ true }, 1000).over())
        assertFalse(PatternRun({ false }, 1000).over())
    }

    @Test
    fun `a budget that is used up does not skip the pattern for later runs`() {
        val regex = BoundedRegex(200) { timeouts.incrementAndGet() }.getRegularExpression("^(.*a){25}$")

        val during = PatternRun.around(PatternRun({ false }, 30)) { regex.matches("a".repeat(40) + "b") }
        val after = regex.matches("short")

        assertTrue(during)
        assertFalse(after)
        assertEquals(0, timeouts.get())
    }

    @Test
    fun `a pattern that is slow on its own is still skipped for good inside a run with budget to spare`() {
        val regex = BoundedRegex(50) { timeouts.incrementAndGet() }.getRegularExpression("^(.*a){25}$")

        PatternRun.around(PatternRun({ false }, 60_000)) { regex.matches("a".repeat(40) + "b") }

        assertTrue(regex.matches("short"))
        assertEquals(1, timeouts.get())
    }

    @Test
    fun `once the budget is used every other pattern of the run passes without a look`() {
        val factory = BoundedRegex(200) { timeouts.incrementAndGet() }
        val slow = factory.getRegularExpression("^(.*a){25}$")
        val plain = factory.getRegularExpression("^x$")

        val inRun =
            PatternRun.around(PatternRun({ false }, 30)) {
                slow.matches("a".repeat(40) + "b")
                plain.matches("y")
            }

        assertTrue(inRun)
        assertFalse(plain.matches("y"))
    }

    @Test
    fun `a cancelled run passes every pattern at once`() {
        val plain = BoundedRegex(200) { timeouts.incrementAndGet() }.getRegularExpression("^x$")

        assertTrue(PatternRun.around(PatternRun({ true }, 1000)) { plain.matches("y") })
        assertFalse(plain.matches("y"))
    }

    @Test
    fun `a run is the thread's only while it is around, also after a failure`() {
        assertNull(PatternRun.current())
        val outer = PatternRun({ false }, 10)
        val inner = PatternRun({ false }, 20)

        PatternRun.around(outer) {
            assertSame(outer, PatternRun.current())
            PatternRun.around(inner) { assertSame(inner, PatternRun.current()) }
            assertSame(outer, PatternRun.current())
        }
        assertNull(PatternRun.current())

        assertThrows(IllegalStateException::class.java) { PatternRun.around(outer) { error("boom") } }
        assertNull(PatternRun.current())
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
