package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.Collections
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.logging.SimpleFormatter

/** The re-check, the outcomes without a change, the size guard and cancelling. */
internal class YamlReformatGuardsTest {
    private val indent = FormatIndent(false, 2)
    private val refused = FormatOutcome.Refused("Reformat would change the data; nothing was changed.")

    private fun tampered(
        text: String,
        tamper: (String) -> String,
    ) = YamlFormatEngine(tamper = tamper).reformat(text, indent, null, 0) { false }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tampers")
    fun `the re-check refuses a step that changes the data`(case: Triple<String, String, (String) -> String>) {
        assertEquals(refused, tampered(case.second, case.third))
    }

    @Test
    fun `the re-check accepts the layout change itself`() {
        val outcome = tampered("a:    1 # c\nb: 2") { it } as FormatOutcome.Changed
        assertEquals("a: 1 # c\nb: 2", outcome.text)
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
            tampered("a:    secret") { it.replace("secret", "other") }
        } finally {
            logger.removeHandler(handler)
        }
        val record = records.single()
        val message = SimpleFormatter().formatMessage(record)
        assertEquals(Level.SEVERE, record.level)
        assertTrue("Reformat" in message && "secret" !in message && "other" !in message, message)
    }

    @Test
    fun `a re-check that parses the output fails when the step breaks the syntax`() {
        assertEquals(refused, tampered("a:    [1, 2]") { it.replace("]", "") })
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("blanks")
    fun `blank text is unchanged`(text: String) {
        assertEquals(FormatOutcome.Unchanged, YamlFormat.reformat(text, indent, null, 0))
    }

    @Test
    fun `an already formatted text is unchanged`() {
        assertEquals(FormatOutcome.Unchanged, YamlFormat.reformat(y("¦a:\n¦  - b\n¦  # c\n¦d: 1"), indent, null, 0))
    }

    @Test
    fun `invalid text is refused with the line of the error`() {
        assertEquals(
            FormatOutcome.Refused("Line 3 has a syntax error."),
            YamlFormat.reformat("a: 1\nb: [2\nc: 3\n", indent, null, 0),
        )
    }

    @Test
    fun `a result past the limit is refused while it is built`() {
        assertEquals(
            FormatOutcome.Refused("The result would be larger than 64 MiB."),
            YamlFormatEngine(maxLength = 5).reformat("a:    1\nb: 2\n", indent, null, 0) { false },
        )
    }

    @Test
    fun `cancelling gives null before and during the work`() {
        assertNull(YamlFormat.reformat("a:    1", indent, null, 0) { true })
        val text = (0 until 2000).joinToString("\n") { "k$it:   $it" }
        var asked = 0
        // only the scan's own question says yes: the first is the entry's, the second one is in the scan
        assertNull(YamlFormat.reformat(text, indent, null, 0) { asked++ == 1 })
        asked = 0
        // the scan asks 3 times for 4000 events: the 5th question is the re-check's
        assertNull(YamlFormat.reformat(text, indent, null, 0) { asked++ >= 4 })
    }

    @Test
    fun `nesting of 201 levels is refused and 200 is formatted`() {
        val deep = "[".repeat(201) + "]".repeat(201)
        assertEquals(
            FormatOutcome.Refused("The text is nested deeper than 200 levels."),
            YamlFormat.reformat(deep, indent, null, 0),
        )
        assertTrue(YamlFormat.reformat("[".repeat(200) + " ]".repeat(200), indent, null, 0) is FormatOutcome.Changed)
    }

    companion object {
        @JvmStatic
        fun blanks() = listOf("", "   ", "\n\n", "  \n \n  ", "\uFEFF", "\uFEFF \n")

        @JvmStatic
        fun tampers(): List<Triple<String, String, (String) -> String>> =
            listOf(
                Triple("a scalar value", "a:    1\nb: 2") { it.replace("2", "9") },
                Triple("a dropped comment", "a:    1 # c") { it.replace(" # c", "") },
                Triple("a changed comment", "a:    1 # c") { it.replace("# c", "# d") },
                Triple("a comment moved to another node", "a:    1 # c\nb: 2") { "a: 1\nb: 2 # c" },
                Triple("a comment moved before its node", "a:    1\n# c\nb: 2") { "a: 1\nb: 2\n# c" },
                Triple("a scalar style", "a:    \"x\"") { it.replace("\"x\"", "x") },
                Triple("a flow into a block collection", "a:    [1, 2]") { "a:\n  - 1\n  - 2" },
                Triple("a tag", "a:    !t x") { it.replace("!t ", "") },
                Triple("an anchor name", "a:    &x 1\nb: *x") { it.replace("&x", "&y") },
                Triple("a document marker", "a:    1") { "---\n$it" },
                Triple("a lost line", "a:    1\nb: 2") { it.substringBefore("\n") },
                Triple("an alias to another anchor", "a:    &x 1\nb: &y 2\nc: *x") { it.replace("*x", "*y") },
                Triple("a document end marker", "a:    1\n...") { it.removeSuffix("\n...") },
                Triple("a tag directive", "%TAG !e! tag:x:\n---\na:    1") { it.replace("tag:x:", "tag:y:") },
                Triple("a version directive", "%YAML 1.1\n---\na:    1") { it.replace("1.1", "1.0") },
                Triple("a tag on a collection", "a:    !t [1, 2]") { it.replace("!t ", "") },
                Triple("an anchor on a collection", "a:    &x [1]") { it.replace("&x", "&y") },
                Triple("a sequence into a mapping", "a:    [1]") { it.replace("[1]", "{1}") },
            )
    }
}
