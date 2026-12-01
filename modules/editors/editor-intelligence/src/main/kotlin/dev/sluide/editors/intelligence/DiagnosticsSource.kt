package dev.sluide.editors.intelligence

import dev.sluide.editors.core.OffsetEdit
import java.nio.file.Path

/**
 * Diagnostics for editors no language server serves (ADR 0196), shown as a server's are (ADR 0148): underlines, gutter
 * icons and the hover section. Registered with [CodeIntelligence.addDiagnosticsSource]; asked once when an editor
 * attaches, then after each change with a delay that grows with the text, at most once at a time per editor.
 */
fun interface DiagnosticsSource {
    /** Off the FX thread on a snapshot; returns early (any result) once [cancelled] is true. */
    fun analyze(
        file: Path,
        text: String,
        cancelled: () -> Boolean,
    ): List<SourceDiagnostic>
}

/**
 * One finding of a [DiagnosticsSource] at [start, end), whole-document UTF-16 offsets into the text it analysed; an
 * empty range shows on the character after it, or before it at a line's end. Offsets outside the text are clamped.
 */
data class SourceDiagnostic(
    val start: Int,
    val end: Int,
    val severity: SourceSeverity,
    val message: String,
    /** Shown after the source's name in the hover, e.g. `JSON · duplicate-key`. */
    val code: String? = null,
    val fixes: List<SourceFix> = emptyList(),
)

/** How bad a [SourceDiagnostic] is: a red, amber or blue underline. */
enum class SourceSeverity { ERROR, WARNING, INFORMATION }

/** A fix of a [SourceDiagnostic]: [edits] with offsets into the text the source analysed, applied as one step. */
data class SourceFix(
    val title: String,
    val edits: List<OffsetEdit>,
)
