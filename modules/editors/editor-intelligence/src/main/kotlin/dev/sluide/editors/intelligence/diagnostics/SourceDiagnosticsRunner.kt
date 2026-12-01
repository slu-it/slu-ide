package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.StyledRange
import dev.sluide.editors.core.TextChange
import dev.sluide.editors.intelligence.DiagnosticsSource
import dev.sluide.editors.intelligence.SourceFix
import dev.sluide.editors.intelligence.binding.SourceRunner
import java.util.concurrent.Executor
import kotlin.time.Duration

/**
 * The diagnostics of one editor from a [DiagnosticsSource] (ADR 0196), analysed by a [SourceRunner] (at once, then
 * after the delay since the last change, one at a time, a result for an older text dropped, a failure showing nothing).
 * Shown as the overlay layer [DIAGNOSTICS_LAYER], which follows edits, and through [shown] (the gutter); between runs
 * the diagnostics follow the edits ([followEdit]). FX thread, except the analysis.
 */
internal class SourceDiagnosticsRunner(
    private val editor: ExtensibleCodeEditor,
    name: String,
    source: DiagnosticsSource,
    executor: Executor,
    dispatch: (Runnable) -> Unit,
    schedule: (Duration, () -> Unit) -> AutoCloseable,
    private val shown: () -> Unit,
) : DiagnosticsOwner,
    AutoCloseable {
    private var placed: List<PlacedDiagnostic> = emptyList()

    /** The overlay ranges last set, followed through the edits as the editor follows them. */
    private var shownRanges: List<StyledRange> = emptyList()

    private val edits = editor.onTextChange(::followEdits)

    // Last: it analyses at once, and a result can arrive before the constructor returns.
    private val runner =
        SourceRunner(
            editor,
            "$name diagnostics",
            executor,
            dispatch,
            schedule,
            { file, text, cancelled -> placeSourceDiagnostics(name, source.analyze(file, text, cancelled), text) },
        ) { result ->
            placed = result.orEmpty()
            show()
        }

    /** The version of the editor's text: one more with each change since the runner started. */
    val version: Int get() = runner.version

    /**
     * The version of the text the diagnostics shown were made for (no diagnostics after a failure), `null` before the
     * first result; while it equals [version] the offsets of their fixes fit the editor's text ([fixesAt]).
     */
    val analysedVersion: Int? get() = runner.resultVersion

    /** Whether a result has come in yet; `false` right after opening, when the quick fixes cannot know. */
    val checked: Boolean get() = analysedVersion != null

    override fun diagnostics(): List<PlacedDiagnostic> = placed

    /**
     * The fixes of the diagnostics at [start, end) as the quick fixes of ADR 0148 pick them (at a caret those it is in
     * or at either end of, with a selection those overlapping it), in their order; their edits' offsets fit the
     * editor's text. `null` while the text changed since the shown diagnostics were found, or before any were.
     */
    fun fixesAt(
        start: Int,
        end: Int,
    ): List<SourceFix>? =
        if (!runner.fresh) {
            null
        } else {
            diagnosticsFor(placed, start, end).flatMap { at ->
                // placeSourceDiagnostics alone sets the data, always to the finding's fixes.
                @Suppress("UNCHECKED_CAST")
                at.diagnostic.data as List<SourceFix>
            }
        }

    private fun followEdits(change: TextChange) {
        placed = followEdit(placed, change)
        shownRanges = diagnosticRanges(placed)
    }

    /**
     * The editor's file was renamed and the source still applies: what shows was found for the old name, so it goes
     * (a result out now is dropped) and the source analyses again at once, or as soon as the analysis out has ended.
     */
    fun fileChanged() {
        placed = emptyList()
        show()
        runner.fileChanged()
    }

    /**
     * The source's answer may differ for the same text now (`refreshSources`): it analyses again at once, or as soon as
     * the analysis out has ended; what shows stays until then.
     */
    fun refresh() = runner.rerun()

    private fun show() {
        val ranges = diagnosticRanges(placed)
        if (ranges != shownRanges) {
            editor.overlay(DIAGNOSTICS_LAYER, ranges, true)
            shownRanges = ranges
        }
        shown()
    }

    override fun close() {
        runner.close()
        edits.close()
        placed = emptyList()
        editor.overlay(DIAGNOSTICS_LAYER, emptyList(), true)
    }
}
