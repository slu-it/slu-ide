package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.intelligence.binding.BindingFeature
import dev.sluide.editors.intelligence.binding.DocumentBinding
import dev.sluide.editors.intelligence.binding.LineIndex
import dev.sluide.editors.intelligence.edits.BindingEditTarget
import dev.sluide.editors.intelligence.edits.WorkspaceEdits
import dev.sluide.editors.intelligence.quickfix.QuickFixes
import dev.sluide.editors.intelligence.ui.fxDelay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** The stylesheet of the underlines, the gutter icons and the hover sections. */
internal val DIAGNOSTICS_CSS: String =
    checkNotNull(DiagnosticsFeature::class.java.getResource("diagnostics.css")).toExternalForm()

/**
 * Diagnostics and quick fixes of a bound editor (ADR 0148): the diagnostics ([DocumentDiagnostics]) underlined in the
 * text, as icons in the gutter ([gutterOf], one column per editor for its life) and first in the hover, and through
 * [EditorDiagnostics] for the features that act on them; Alt+Enter and "Show Quick Fixes" ([QuickFixes]) apply the
 * server's fixes through [WorkspaceEdits]. FX thread.
 *
 * @param pullDelay how long after the last change the diagnostics are pulled again.
 * @param workspaceEdits how a binding's workspace edits are applied.
 */
internal class DiagnosticsFeature(
    libraryReadOnly: () -> Boolean,
    private val pullDelay: Duration = 300.milliseconds,
    private val schedule: (Duration, () -> Unit) -> AutoCloseable = ::fxDelay,
    private val workspaceEdits: (
        DocumentBinding,
    ) -> WorkspaceEdits = { WorkspaceEdits(BindingEditTarget(it), libraryReadOnly = libraryReadOnly) },
) : BindingFeature {
    override fun attach(binding: DocumentBinding): AutoCloseable {
        val editor = binding.editor
        val gutter = gutterOf(editor)
        val stylesheet = editor.addStylesheet(DIAGNOSTICS_CSS)
        val diagnostics = DocumentDiagnostics(binding, pullDelay, schedule) { gutter.changed() }
        gutter.show {
            // One line index per marker update, made only if a diagnostic asks for its line.
            val lines = lazy(LazyThreadSafetyMode.NONE) { LineIndex(binding.document.text) }
            diagnostics.all to { offset: Int -> lines.value.lineOf(offset) }
        }
        val owner = EditorDiagnostics.own(editor) { diagnostics.all }
        val hover = binding.hovers.add(diagnosticHover({ diagnostics.all }, DIAGNOSTICS_CSS))
        val quickFixes = QuickFixes(binding, { diagnostics.all }, workspaceEdits(binding))
        return AutoCloseable {
            quickFixes.close()
            hover.close()
            owner.close()
            diagnostics.close()
            gutter.show(null)
            stylesheet.close()
        }
    }
}
