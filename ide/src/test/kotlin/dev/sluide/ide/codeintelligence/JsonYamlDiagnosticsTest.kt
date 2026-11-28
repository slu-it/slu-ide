package dev.sluide.ide.codeintelligence

import dev.sluide.codeintelligence.SourceFix
import dev.sluide.codeintelligence.SourceSeverity
import dev.sluide.fileviewers.OffsetEdit
import dev.sluide.jsonyaml.Finding
import dev.sluide.jsonyaml.FindingFix
import dev.sluide.jsonyaml.FindingSeverity
import dev.sluide.jsonyaml.TextEdit
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JsonYamlDiagnosticsTest {
    @Test
    fun `a finding maps to a diagnostic with its range, severity, message, code and fix edits`() {
        val fix = FindingFix("Quote value", listOf(TextEdit(3, 5, "\"no\""), TextEdit(7, 7, "x")))
        val finding = Finding(3, 5, FindingSeverity.WARNING, "no is false", "yaml11-boolean", listOf(fix))

        val diagnostic = sourceDiagnostic(finding)

        assertEquals(3, diagnostic.start)
        assertEquals(5, diagnostic.end)
        assertEquals(SourceSeverity.WARNING, diagnostic.severity)
        assertEquals("no is false", diagnostic.message)
        assertEquals("yaml11-boolean", diagnostic.code)
        assertEquals(
            listOf(SourceFix("Quote value", listOf(OffsetEdit(3, 5, "\"no\""), OffsetEdit(7, 7, "x")))),
            diagnostic.fixes,
        )
    }

    @Test
    fun `an error finding maps to an error diagnostic without fixes`() {
        val diagnostic = sourceDiagnostic(Finding(0, 1, FindingSeverity.ERROR, "bad", "syntax"))

        assertEquals(SourceSeverity.ERROR, diagnostic.severity)
        assertEquals(emptyList(), diagnostic.fixes)
    }

    @Test
    fun `the JSON source takes the dialect from the path at each run`() {
        val text = "{\"a\": 1 /* c */}"

        assertEquals(
            listOf("comment"),
            jsonDiagnosticsSource.analyze(Path.of("a.json"), text) { false }.map { it.code },
        )
        assertEquals(emptyList(), jsonDiagnosticsSource.analyze(Path.of("a.jsonc"), text) { false })
    }

    @Test
    fun `the JSON source passes cancelled on`() {
        val text = "[" + "1,".repeat(5000) + "1]"
        var asked = 0

        jsonDiagnosticsSource.analyze(Path.of("a.json"), text) { asked++ >= 0 }

        assertTrue(asked > 0, "cancelled was never asked")
    }

    @Test
    fun `the YAML source reports the findings of the text`() {
        val diagnostics = yamlDiagnosticsSource.analyze(Path.of("a.yaml"), "country: no\n") { false }

        assertEquals(listOf("yaml11-boolean"), diagnostics.map { it.code })
        assertEquals(listOf("Quote value"), diagnostics.single().fixes.map { it.title })
    }

    @Test
    fun `the YAML source passes cancelled on`() {
        var asked = 0

        yamlDiagnosticsSource.analyze(Path.of("a.yaml"), "a: [" + "1, ".repeat(5000) + "1]\n") { asked++ >= 0 }

        assertTrue(asked > 0, "cancelled was never asked")
    }
}
