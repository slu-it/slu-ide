package dev.sluide.editors.jsonyaml.schema

import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.SourceDiagnostic
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.SourceSeverity
import dev.sluide.jsonschema.RequiredFix
import dev.sluide.jsonschema.SchemaFinding
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaValidation
import dev.sluide.jsonyaml.JsonDocument
import dev.sluide.jsonyaml.JsonTrees
import dev.sluide.jsonyaml.isYamlFile
import dev.sluide.jsonyaml.jsonDialectOf
import java.nio.file.Path

/** The most findings one editor shows, as in json-yaml's checks. */
internal const val MAX_DIAGNOSTICS = 1000

/**
 * This source's findings, and when the text has no syntax error the schema warnings of [schemas] after them (ADR 0200):
 * the first [MAX_DIAGNOSTICS] of both. [projectFolder] bounds local `$schema` paths.
 */
internal fun DiagnosticsSource.withSchemas(
    schemas: JsonSchemas,
    projectFolder: () -> Path?,
): DiagnosticsSource =
    // A syntax error leaves no tree (JsonTrees gives none), so no schema warning follows one.
    DiagnosticsSource { file, text, cancelled ->
        val checks = analyze(file, text, cancelled)
        (checks + schemaDiagnostics(schemas, file, text, projectFolder(), cancelled)).take(MAX_DIAGNOSTICS)
    }

/**
 * The trees of the documents of [text] of [file] (JSON or YAML by its name): empty for a syntax error, for JSON Lines
 * (JsonTrees gives none) and for a cancel.
 */
internal fun schemaTrees(
    file: Path,
    text: String,
    cancelled: () -> Boolean,
): List<JsonDocument> =
    if (isYamlFile(file)) {
        JsonTrees.yaml(text, cancelled)
    } else {
        jsonDialectOf(file)?.let { JsonTrees.json(text, it, cancelled) }
    }.orEmpty()

/** The schema warnings of [text] of [file]: none for a text over [SCHEMA_TEXT_LIMIT] or without a tree. */
internal fun schemaDiagnostics(
    schemas: JsonSchemas,
    file: Path,
    text: String,
    root: Path?,
    cancelled: () -> Boolean,
): List<SourceDiagnostic> {
    if (text.length > SCHEMA_TEXT_LIMIT) return emptyList()
    val docs = schemaTrees(file, text, cancelled)
    val yaml = isYamlFile(file)
    val refs = schemas.schemasFor(file, text, docs, root)
    val found = mutableListOf<SourceDiagnostic>()
    for ((doc, ref) in docs.zip(refs)) {
        if (ref == null) continue
        val findings = SchemaValidation.validate(schemas.store, ref, doc, text, yaml, cancelled) ?: return emptyList()
        findings.mapTo(found) { schemaDiagnostic(schemas, ref, doc, text, yaml, it) }
    }
    return found
}

private fun schemaDiagnostic(
    schemas: JsonSchemas,
    ref: SchemaRef,
    doc: JsonDocument,
    text: String,
    yaml: Boolean,
    finding: SchemaFinding,
): SourceDiagnostic {
    val edits =
        finding.missing
            ?.let { RequiredFix.edits(schemas.store, ref, text, yaml, doc, finding.path, it) }
            .orEmpty()
    val fixes =
        if (edits.isEmpty()) {
            emptyList()
        } else {
            listOf(SourceFix("Add required keys", edits.map { OffsetEdit(it.start, it.end, it.text) }))
        }
    return SourceDiagnostic(
        finding.start,
        finding.end,
        SourceSeverity.WARNING,
        finding.message,
        "schema: ${ref.name}",
        fixes,
    )
}
