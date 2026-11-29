package dev.sluide.jsonyaml

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals

/** The YAML 1.1 versus 1.2 traps in plain values (`yaml11-*`, `version-float`) and their quick fix. */
class YamlTrapsTest {
    private fun check(text: String) = YamlChecks.check(text)

    private fun List<Finding>.where() = map { "${it.code}@${it.start}-${it.end}" }

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource(
        "yes, true",
        "Yes, true",
        "YES, true",
        "on, true",
        "On, true",
        "ON, true",
        "no, false",
        "No, false",
        "NO, false",
        "off, false",
        "Off, false",
        "OFF, false",
    )
    fun `boolean words are warned with the 1_1 value`(
        word: String,
        truth: String,
    ) {
        val finding = check("a: $word\n").single()
        assertEquals("yaml11-boolean", finding.code)
        assertEquals(FindingSeverity.WARNING, finding.severity)
        assertEquals(
            "$word is the boolean $truth in YAML 1.1 (PyYAML, SnakeYAML, Spring Boot) but the string \"$word\" in YAML 1.2.",
            finding.message,
        )
        assertEquals(3, finding.start)
        assertEquals(3 + word.length, finding.end)
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
        "0755, 'the octal number 493 in YAML 1.1 but 755'",
        "-0755, 'the octal number -493 in YAML 1.1 but -755'",
        "+010, 'the octal number 8 in YAML 1.1 but 10'",
        "00777, 'the octal number 511 in YAML 1.1 but 777'",
    )
    fun `old octal numbers say both readings`(
        value: String,
        reading: String,
    ) {
        val finding = check("a: $value\n").single()
        assertEquals("yaml11-octal", finding.code)
        assertEquals("$value is $reading in YAML 1.2.", finding.message)
    }

    @Test
    fun `a 1_2 octal number says the string it is in 1_1`() {
        val finding = check("a: 0o755\n").single()
        assertEquals("yaml11-octal", finding.code)
        assertEquals("0o755 is 493 in YAML 1.2 but the string \"0o755\" in YAML 1.1.", finding.message)
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
        "22:22, 1342",
        "1:30, 90",
        "-1:30, -90",
        "+190:20:30, 685230",
        "1_0:30, 630",
        "1:30.5, 90.5",
        "08:30.5, 510.5",
        "1:30., 90.0",
        "-1:30.25, -90.25",
    )
    fun `base 60 numbers say their 1_1 value`(
        value: String,
        number: String,
    ) {
        val finding = check("a: $value\n").single()
        assertEquals("yaml11-base60", finding.code)
        assertEquals(
            "$value is the number $number in YAML 1.1 (base 60) but the string \"$value\" in YAML 1.2.",
            finding.message,
        )
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
        "3.10, 3.1",
        "1.00, 1.0",
        "-3.10, -3.1",
        "10.100, 10.1",
        "1.2.30, ",
        "03.10, 3.1",
        "0.10, 0.1",
    )
    fun `version-like floats say the number they are`(
        value: String,
        number: String?,
    ) {
        if (number == null) {
            assertEquals(emptyList(), check("a: $value\n").where())
            return
        }
        val finding = check("a: $value\n").single()
        assertEquals("version-float", finding.code)
        assertEquals("$value is the number $number. Quote it if it is a version.", finding.message)
    }

    @ParameterizedTest(name = "{0} is no trap")
    @ValueSource(
        strings = [
            "\"no\"", "'no'", "y", "n", "true", "false", "nope", "3.1", "3.11", "2.0", "1.2.3", "0", "8", "08",
            "07", "00", "01", "0o8", "1:60", ":22", "a:22", "1.5", "3.100x", "~", "null", "'0755'",
            "\"22:22\"", "0x10", "1e3", "08:30", "01:30", "0:30", "00:00",
        ],
    )
    fun `plain values that are no trap`(value: String) {
        val text = "a: $value\n"
        assertEquals(emptyList(), check(text).where(), text)
    }

    @Test
    fun `a key is never a trap, also not in a flow mapping`() {
        assertEquals(emptyList(), check("no: 1\non: 2\n0755: 3\n22:22: x\n").where())
        assertEquals(emptyList(), check("on:\n  push: {}\n").where())
        assertEquals(listOf("yaml11-boolean@11-13"), check("{no: 1, a: no}").where())
    }

    @Test
    fun `sequence items and flow sequence items are values`() {
        assertEquals(listOf("yaml11-boolean@2-4"), check("- no\n").where())
        assertEquals(listOf("yaml11-boolean@1-3", "yaml11-boolean@5-8"), check("[no, yes]").where())
        assertEquals(listOf("yaml11-boolean@7-9"), check("a:\n  - no\n").where())
    }

    @Test
    fun `a root scalar is no value of a mapping or sequence`() {
        assertEquals(emptyList(), check("no\n").where())
    }

    @Test
    fun `block scalars and quoted values are no traps`() {
        assertEquals(emptyList(), check("a: |\n  no\nb: >\n  yes\n").where())
    }

    @Test
    fun `an anchored value is a trap placed at its text`() {
        val findings = check("a: &x no\nb: *x\n")
        assertEquals(listOf("yaml11-boolean@6-8"), findings.where())
    }

    @Test
    fun `a tagged value is explicit and no trap`() {
        assertEquals(emptyList(), check("a: !!str no\nb: !!bool no\n").where())
    }

    @Test
    fun `the fix quotes the value with two inserts`() {
        val text = "a: no\nb: 0755\n"
        val findings = check(text)
        val fix = findings[0].fixes.single()
        assertEquals("Quote value", fix.title)
        assertEquals(listOf(TextEdit(3, 3, "\""), TextEdit(5, 5, "\"")), fix.edits)
        assertEquals("a: \"no\"\nb: \"0755\"\n", apply(text, findings.flatMap { it.fixes.flatMap { f -> f.edits } }))
    }

    @Test
    fun `the fix of a value after supplementary characters uses UTF-16 offsets`() {
        val text = "\uD83D\uDE00: no\n"
        val finding = check(text).single()
        assertEquals("\uD83D\uDE00: \"no\"\n", apply(text, finding.fixes.single().edits))
    }

    @Test
    fun `a trap value after a supplementary character key is placed in UTF-16 offsets`() {
        assertEquals(listOf("yaml11-boolean@4-6"), check("\uD83D\uDE00: no\n").where())
    }

    @Test
    fun `the directive YAML 1_2 silences the traps of its document only`() {
        assertEquals(emptyList(), check("%YAML 1.2\n---\na: no\nb: 0755\nc: 22:22\n").where())
        assertEquals(listOf("version-float"), check("%YAML 1.2\n---\nd: 3.10\n").map { it.code })
        assertEquals(1, check("%YAML 1.2\n---\na: no\n---\nb: no\n").size)
        assertEquals(1, check("a: no\n...\n%YAML 1.2\n---\nb: no\n").size)
        assertEquals(emptyList(), check("a: 1\n...\n%YAML 1.2\n---\nb: no\n").where())
    }

    @Test
    fun `the directive YAML 1_1 and a missing directive keep the traps`() {
        assertEquals(1, check("%YAML 1.1\n---\na: no\n").size)
        assertEquals(1, check("---\na: no\n").size)
        assertEquals(1, check("# %YAML 1.2\na: no\n").size)
    }

    @Test
    fun `a directive with a comment and a BOM still silences`() {
        assertEquals(emptyList(), check("\uFEFF%YAML 1.2 # spec\n---\na: no\n").where())
    }

    @Test
    fun `a text line that looks like the directive in a block scalar does not silence`() {
        assertEquals(1, check("t: |\n  %YAML 1.2\nb: no\n").size)
    }

    @Test
    fun `very long values are no traps and cost no stack`() {
        val long = "0" + "1".repeat(200)
        assertEquals(emptyList(), check("a: $long\n").where())
        assertEquals(emptyList(), check("a: ${"1:".repeat(100000)}1\n").where())
    }

    @Test
    fun `a value of 100 characters is checked and one of 101 is not`() {
        assertEquals(listOf("yaml11-octal"), check("a: 0${"1".repeat(99)}\n").map { it.code })
        assertEquals(emptyList(), check("a: 0${"1".repeat(100)}\n").where())
    }

    @Test
    fun `traps and other findings are sorted by start`() {
        val findings = check("a: no\nb: 1\nb: 2\nc: *z\nd: on\n")
        assertEquals(findings.map { it.start }.sorted(), findings.map { it.start })
        assertEquals(
            listOf("yaml11-boolean", "duplicate-key", "undefined-alias", "yaml11-boolean"),
            findings.map { it.code },
        )
    }

    @Test
    fun `no more than 1000 findings and the first ones stay`() {
        val findings = check("- no\n".repeat(1500))
        assertEquals(1000, findings.size)
        assertEquals(2, findings.first().start)
        assertEquals(2 + 5 * 999, findings.last().start)
    }

    private fun apply(
        text: String,
        edits: List<TextEdit>,
    ): String {
        var out = text
        for (edit in edits.sortedByDescending { it.start }) {
            out = out.substring(0, edit.start) + edit.text + out.substring(edit.end)
        }
        return out
    }
}
