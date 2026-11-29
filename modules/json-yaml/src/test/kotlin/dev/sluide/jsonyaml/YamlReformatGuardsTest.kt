package dev.sluide.jsonyaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

/** The re-check, the outcomes without a change, the size guard and cancelling. */
internal class YamlReformatGuardsTest {
    private val indent = FormatIndent(false, 2)
    private val refused = FormatOutcome.Refused("Reformat would change the data; nothing was changed.")

    private fun tampered(
        text: String,
        tamper: (String) -> String,
    ) = YamlFormatEngine(tamper = tamper).reformat(text, indent, null, 0) { false }

    /** A step that breaks the data; the name is the test's name (a lambda's name differs in every JVM). */
    class Tamper(
        val name: String,
        val text: String,
        val step: (String) -> String,
    ) {
        override fun toString() = name
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tampers")
    fun `the re-check refuses a step that changes the data`(case: Tamper) {
        assertEquals(refused, tampered(case.text, case.step))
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

    /** A question that says yes only when asked from a class named [phase]: scan, layout or re-check. */
    private fun cancelIn(phase: String): () -> Boolean =
        {
            Thread.currentThread().stackTrace.any {
                it.className == "dev.sluide.jsonyaml.$phase" || it.className.startsWith("dev.sluide.jsonyaml.$phase\$")
            }
        }

    @ParameterizedTest(name = "{0}")
    @MethodSource("phases")
    fun `cancelling gives null in every phase`(phase: String) {
        val text = (0 until 3000).joinToString("\n") { "k$it:   $it" }
        assertNull(YamlFormat.reformat(text, indent, null, 0, cancelIn(phase)))
    }

    @Test
    fun `cancelling before the work gives null`() {
        assertNull(YamlFormat.reformat("a:    1", indent, null, 0) { true })
    }

    @Test
    fun `YAML is laid out with spaces even when the editor indents with tabs`() {
        val outcome = YamlFormat.reformat("a:\n  b: 1", FormatIndent(true, 4), null, 0) as FormatOutcome.Changed
        assertEquals("a:\n    b: 1", outcome.text)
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
        fun phases() = listOf("YamlScanner", "YamlReformat", "YamlFingerprint")

        @JvmStatic
        fun blanks() = listOf("", "   ", "\n\n", "  \n \n  ", "\uFEFF", "\uFEFF \n")

        @JvmStatic
        fun tampers(): List<Tamper> =
            listOf(
                Tamper("a scalar value", "a:    1\nb: 2") { it.replace("2", "9") },
                Tamper("a dropped comment", "a:    1 # c") { it.replace(" # c", "") },
                Tamper("a changed comment", "a:    1 # c") { it.replace("# c", "# d") },
                Tamper("a comment moved to another node", "a:    1 # c\nb: 2") { "a: 1\nb: 2 # c" },
                Tamper("a comment moved before its node", "a:    1\n# c\nb: 2") { "a: 1\nb: 2\n# c" },
                Tamper("a scalar style", "a:    \"x\"") { it.replace("\"x\"", "x") },
                Tamper("a flow into a block collection", "a:    [1, 2]") { "a:\n  - 1\n  - 2" },
                Tamper("a tag", "a:    !t x") { it.replace("!t ", "") },
                Tamper("an anchor name", "a:    &x 1\nb: *x") { it.replace("&x", "&y") },
                Tamper("a document marker", "a:    1") { "---\n$it" },
                Tamper("a lost line", "a:    1\nb: 2") { it.substringBefore("\n") },
                Tamper("an alias to another anchor", "a:    &x 1\nb: &y 2\nc: *x") { it.replace("*x", "*y") },
                Tamper("a document end marker", "a:    1\n...") { it.removeSuffix("\n...") },
                Tamper("a tag directive", "%TAG !e! tag:x:\n---\na:    1") { it.replace("tag:x:", "tag:y:") },
                Tamper("a version directive", "%YAML 1.1\n---\na:    1") { it.replace("1.1", "1.0") },
                Tamper("a tag on a collection", "a:    !t [1, 2]") { it.replace("!t ", "") },
                Tamper("an anchor on a collection", "a:    &x [1]") { it.replace("&x", "&y") },
                Tamper("a sequence into a mapping", "a:    [1]") { it.replace("[1]", "{1}") },
                Tamper("a scalar tag", "a:    !t x") { it.replace("!t", "!u") },
                Tamper("a scalar style name", "a:    'x'") { it.replace("'x'", "\"x\"") },
                Tamper("a collection tag", "a:    !t [1]") { it.replace("!t", "!u") },
                Tamper("a flow mapping into a sequence", "a:    {k: v}") { "a: [k, v]" },
            )
    }
}
