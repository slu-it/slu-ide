package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.SourceSeverity
import org.eclipse.lsp4j.DiagnosticSeverity
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * How a diagnostics source's findings become placed lsp4j diagnostics (the hover, the gutter and the underlines read
 * those unchanged).
 */
class SourceDiagnosticsTest {
    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource("ERROR, Error", "WARNING, Warning", "INFORMATION, Information")
    fun `each severity maps to the lsp4j one`(
        severity: SourceSeverity,
        expected: DiagnosticSeverity,
    ) {
        val placed = placeSourceDiagnostics("JSON", listOf(SourceDiagnostic(0, 1, severity, "m")), "ab")

        assertEquals(expected, placed.single().diagnostic.severity)
    }

    @Test
    fun `a finding becomes a diagnostic with the message, the source name, the code and the fixes as data`() {
        val fix = SourceFix("Quote value", listOf(OffsetEdit(2, 2, "\""), OffsetEdit(4, 4, "\"")))
        val finding = SourceDiagnostic(2, 4, SourceSeverity.WARNING, "no is false", "yaml11-boolean", listOf(fix))

        val placed = placeSourceDiagnostics("YAML", listOf(finding), "a: no\n").single()

        assertEquals(2 to 4, placed.start to placed.end)
        assertEquals(2 to 4, placed.ownStart to placed.ownEnd)
        assertEquals("no is false", messageOf(placed.diagnostic))
        assertEquals("YAML · yaml11-boolean", hoverContent(placed.diagnostic).origin)
        assertEquals(listOf(fix), placed.diagnostic.data)
    }

    @Test
    fun `without a code the hover names the source only, and without fixes the data is an empty list`() {
        val placed = placeSourceDiagnostics("JSON", listOf(SourceDiagnostic(0, 1, SourceSeverity.ERROR, "m")), "{")

        assertEquals("JSON", hoverContent(placed.single().diagnostic).origin)
        assertNull(placed.single().diagnostic.code)
        assertEquals(emptyList<SourceFix>(), placed.single().diagnostic.data)
    }

    @ParameterizedTest(name = "[{0}, {1}) in \"{2}\" shows at [{3}, {4}), its own range [{5}, {6})")
    @CsvSource(
        // Empty ranges widen as a server's do: the character after, before it at a line's end, none on an empty line.
        "1, 1, ab, 1, 2, 1, 1",
        "2, 2, 'ab\\ncd', 1, 2, 2, 2",
        "1, 1, '\\n\\n', 1, 1, 1, 1",
        // Offsets outside the text are clamped to it, an end before the start to the start.
        "-3, 1, ab, 0, 1, 0, 1",
        "1, 99, ab, 1, 2, 1, 2",
        "5, 9, ab, 1, 2, 2, 2",
        "2, 1, abc, 2, 3, 2, 2",
    )
    fun `ranges are widened when empty and clamped to the text`(
        start: Int,
        end: Int,
        text: String,
        shownStart: Int,
        shownEnd: Int,
        ownStart: Int,
        ownEnd: Int,
    ) {
        val finding = SourceDiagnostic(start, end, SourceSeverity.ERROR, "m")

        val placed = placeSourceDiagnostics("JSON", listOf(finding), text.replace("\\n", "\n")).single()

        assertEquals(
            listOf(shownStart, shownEnd, ownStart, ownEnd),
            listOf(placed.start, placed.end, placed.ownStart, placed.ownEnd),
        )
    }
}
