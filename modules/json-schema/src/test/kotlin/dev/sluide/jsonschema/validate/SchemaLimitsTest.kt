package dev.sluide.jsonschema.validate

import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonschema.SchemaValidation
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeRef
import dev.sluide.jsonschema.validate.SchemaFixtures.fakeStore
import dev.sluide.jsonschema.validate.SchemaFixtures.json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/** Hostile schemas and documents: loops, depth, huge enums, big texts, many findings and cancelling. */
class SchemaLimitsTest {
    @TempDir
    lateinit var cache: Path

    private val limit = Duration.ofSeconds(2)

    private fun <T> within(
        time: Duration,
        block: () -> T,
    ): T = assertTimeoutPreemptively(time, ThrowingSupplier { block() })

    private fun findings(
        schema: String,
        text: String,
    ): List<SchemaFinding> = SchemaFixtures.jsonFindings(cache, schema, text)

    @Test
    fun `a schema that refers to itself is refused, not followed forever`() {
        val found = within(limit) { findings("""{"${'$'}ref": "#"}""", "1") }

        assertEquals(emptyList<SchemaFinding>(), found)
    }

    @Test
    fun `a loop that gets past the depth limit ends in the stack and is refused too`() {
        val store = fakeStore(cache, mapOf("s.json" to """{"${'$'}ref": "#"}"""))
        val limits = ValidationLimits(maxSteps = Long.MAX_VALUE, maxDepth = Int.MAX_VALUE)

        val found = within(limit) { SchemaValidation.validate(store, fakeRef("s.json"), json("1"), { false }, limits) }

        assertEquals(emptyList<SchemaFinding>(), found)
    }

    @Test
    fun `two definitions that refer to each other are refused`() {
        val schema =
            """{"${'$'}ref":"#/definitions/a","definitions":""" +
                """{"a":{"${'$'}ref":"#/definitions/b"},"b":{"${'$'}ref":"#/definitions/a"}}}"""

        assertEquals(emptyList<SchemaFinding>(), within(limit) { findings(schema, "1") })
    }

    @Test
    fun `a recursive schema checks a document 200 levels deep`() {
        val schema = """{"type":"array","items":{"${'$'}ref":"#"}}"""
        val text = "[".repeat(199) + "1" + "]".repeat(199)

        val found = within(limit) { findings(schema, text) }

        assertEquals(listOf("Expected an array, found an integer."), found.map { it.message })
        assertEquals("1", text.substring(found.single().start, found.single().end))
    }

    @Test
    fun `an enum of 200000 values gives a short message`() {
        val values = (0 until 200_000).joinToString(",") { "\"value-$it\"" }

        val found = within(Duration.ofSeconds(10)) { findings("""{"enum":[$values]}""", "\"nope\"") }

        val message = found.single().message
        assertEquals("Expected one of: " + (0 until 10).joinToString(", ") { "\"value-$it\"" } + ", ….", message)
    }

    @Test
    fun `a text of 5 MB is checked within the time a person waits`() {
        val schema =
            """{"type":"array","items":{"type":"object","required":["name"],"properties":""" +
                """{"name":{"type":"string"},"n":{"type":"integer"},"tags":{"type":"array","items":{"type":"string"}}}}}"""
        val text = bigText(5 * 1024 * 1024, mistake = true)
        val doc = json(text)
        val store = fakeStore(cache, mapOf("s.json" to schema))

        val found =
            within(Duration.ofSeconds(3)) {
                SchemaValidation.validate(store, fakeRef("s.json"), doc, text) { false }
            }!!

        assertEquals(listOf("Expected an integer, found a string."), found.map { it.message })
        assertTrue(text.length > 5 * 1024 * 1024)
    }

    @Test
    fun `more than 1000 findings are cut at 1000, the first in the text`() {
        val keys = (1..1500).joinToString(",") { "\"k$it\":1" }
        val text = "{$keys}"

        val found = findings("""{"additionalProperties":false}""", text)

        assertEquals(1000, found.size)
        assertEquals("\"k1\"", text.substring(found.first().start, found.first().end))
        assertEquals(found.map { it.start }.sorted(), found.map { it.start })
    }

    @Test
    fun `a cancel before the work gives null`() {
        val store = fakeStore(cache, mapOf("s.json" to """{"type":"string"}"""))

        assertNull(SchemaValidation.validate(store, fakeRef("s.json"), json("1"), "1") { true })
    }

    @Test
    fun `a cancel that comes at any one of the three checks gives null`() {
        val store = fakeStore(cache, mapOf("s.json" to """{"type":"string"}"""))
        val results =
            (1..3).map { stopAt ->
                val calls = AtomicInteger()
                val doc = json("1")
                SchemaValidation.validate(store, fakeRef("s.json"), doc, "1") { calls.incrementAndGet() == stopAt }
            }

        assertEquals(listOf(null, null, null), results)
    }

    @Test
    fun `a validation that runs past its step budget is refused, not left running`() {
        val items = (1..50).joinToString(",") { """{"type":"object"}""" }
        val schema = """{"items":{"allOf":[$items]}}"""
        val text = "[" + (1..200).joinToString(",") { "{}" } + ",1]"
        val store = fakeStore(cache, mapOf("s.json" to schema))
        val doc = json(text)

        val enough = SchemaValidation.validate(store, fakeRef("s.json"), doc, { false }, ValidationLimits())!!
        val refused =
            SchemaValidation.validate(
                store,
                fakeRef("s.json"),
                doc,
                { false },
                ValidationLimits(maxSteps = 1000),
            )!!

        assertTrue(enough.isNotEmpty(), "without the budget the mistake is found")
        assertEquals(emptyList<SchemaFinding>(), refused)
    }

    @Test
    fun `a validation that goes deeper than the depth limit is refused`() {
        val schema = """{"type":"array","items":{"${'$'}ref":"#"}}"""
        val text = "[".repeat(30) + "1" + "]".repeat(30)
        val store = fakeStore(cache, mapOf("s.json" to schema))
        val doc = json(text)

        val deep =
            SchemaValidation.validate(
                store,
                fakeRef("s.json"),
                doc,
                { false },
                ValidationLimits(maxDepth = 10),
            )!!
        val allowed = SchemaValidation.validate(store, fakeRef("s.json"), doc, { false }, ValidationLimits())!!

        assertEquals(emptyList<SchemaFinding>(), deep)
        assertEquals(1, allowed.size)
    }

    private fun bigText(
        size: Int,
        mistake: Boolean,
    ): String {
        val out = StringBuilder(size + 1024).append('[')
        var n = 0
        while (out.length < size) {
            out.append("""{"name":"item-$n","n":$n,"tags":["alpha","beta","gamma"],"note":"some text to fill"},""")
            n++
        }
        out.append(if (mistake) """{"name":"last","n":"seven"}""" else """{"name":"last"}""").append(']')
        return out.toString()
    }
}
