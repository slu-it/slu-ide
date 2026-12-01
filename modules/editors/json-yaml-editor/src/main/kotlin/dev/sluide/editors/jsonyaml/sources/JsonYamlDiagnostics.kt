package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.jsonyaml.Finding
import dev.sluide.jsonyaml.FindingSeverity
import dev.sluide.jsonyaml.JsonChecks
import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.YamlChecks
import dev.sluide.jsonyaml.jsonDialectOf

/**
 * The live checks of JSON editors (ADR 0196): json-yaml's `JsonChecks` with the dialect of the file's name, taken at
 * each run because a rename within the source runs it again.
 */
internal val jsonDiagnosticsSource =
    DiagnosticsSource { path, text, cancelled ->
        JsonChecks.check(text, jsonDialectOf(path) ?: JsonDialect.STRICT, cancelled).map(::sourceDiagnostic)
    }

/** The live checks of YAML editors (ADR 0196): json-yaml's `YamlChecks`. */
internal val yamlDiagnosticsSource =
    DiagnosticsSource { _, text, cancelled -> YamlChecks.check(text, cancelled).map(::sourceDiagnostic) }

/** json-yaml's [finding] for the editor, one to one: the same range, severity, message, code and fixes. */
internal fun sourceDiagnostic(finding: Finding): SourceDiagnostic =
    SourceDiagnostic(
        finding.start,
        finding.end,
        when (finding.severity) {
            FindingSeverity.ERROR -> SourceSeverity.ERROR
            FindingSeverity.WARNING -> SourceSeverity.WARNING
        },
        finding.message,
        finding.code,
        finding.fixes.map { fix -> SourceFix(fix.title, fix.edits.map { OffsetEdit(it.start, it.end, it.text) }) },
    )
