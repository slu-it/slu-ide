package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceSeverity
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity

/**
 * [diagnostics] of the source [name], analysed on [text], placed in it as a server's are (ADR 0148, ADR 0196): each an
 * lsp4j `Diagnostic` with the severity, message, `source` [name], code and the fixes as `data`; offsets clamped to the
 * text, an empty range [widened]. It has no `range`: it never goes to a server, its place is the placed offsets.
 */
internal fun placeSourceDiagnostics(
    name: String,
    diagnostics: List<SourceDiagnostic>,
    text: CharSequence,
): List<PlacedDiagnostic> =
    diagnostics.map { finding ->
        val start = finding.start.coerceIn(0, text.length)
        val end = finding.end.coerceIn(start, text.length)
        val diagnostic =
            Diagnostic().apply {
                severity = lspSeverity(finding.severity)
                setMessage(finding.message)
                source = name
                setCode(finding.code)
                data = finding.fixes
            }
        val shown = widened(start, end, text)
        PlacedDiagnostic(diagnostic, shown.first, shown.last + 1, start, end)
    }

private fun lspSeverity(severity: SourceSeverity): DiagnosticSeverity =
    when (severity) {
        SourceSeverity.ERROR -> DiagnosticSeverity.Error
        SourceSeverity.WARNING -> DiagnosticSeverity.Warning
        SourceSeverity.INFORMATION -> DiagnosticSeverity.Information
    }
