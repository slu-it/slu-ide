package dev.sluide.codeintelligence.diagnostics

import dev.sluide.codeintelligence.AttachedDiagnostics
import dev.sluide.codeintelligence.DiagnosticsSource
import dev.sluide.codeintelligence.quickfix.SourceQuickFixes
import dev.sluide.codeintelligence.ui.HoverFeature
import dev.sluide.codeintelligence.ui.fxDelay
import dev.sluide.fileviewers.ExtensibleCodeEditor
import javafx.application.Platform
import java.util.concurrent.Executor
import kotlin.time.Duration

/**
 * The diagnostics of an editor no language server serves, from a [DiagnosticsSource] (ADR 0196), shown as a server's
 * are (ADR 0148): underlined ([SourceDiagnosticsRunner]), in the editor's one gutter column ([gutterOf]) and in a hover
 * popup whose only provider is the diagnostics' ([diagnosticHover]); the runner is the editor's owner in
 * [EditorDiagnostics]. FX thread.
 *
 * @param executor runs each analysis; a virtual thread per analysis by default.
 * @param dispatch brings a result back to the FX thread.
 * @param schedule runs the analysis again after the delay since the last change (`sourceDelay`).
 */
internal class SourceDiagnosticsFeature(
    private val executor: Executor = Executor { Thread.ofVirtual().name("diagnostics-source").start(it) },
    private val dispatch: (Runnable) -> Unit = Platform::runLater,
    private val schedule: (Duration, () -> Unit) -> AutoCloseable = ::fxDelay,
    private val hover: HoverFeature = HoverFeature(),
) {
    /** Shows the diagnostics of [source], named [name] in the hover, in [editor] until the handle is closed. */
    fun attach(
        editor: ExtensibleCodeEditor,
        name: String,
        source: DiagnosticsSource,
    ): AttachedDiagnostics {
        val gutter = gutterOf(editor)
        val stylesheet = editor.addStylesheet(DIAGNOSTICS_CSS)
        val runner = SourceDiagnosticsRunner(editor, name, source, executor, dispatch, schedule) { gutter.changed() }
        gutter.show { runner.diagnostics() to { offset: Int -> editor.positionOf(offset).line } }
        val owner = EditorDiagnostics.own(editor, runner)
        val providers = listOf(diagnosticHover(runner::diagnostics, DIAGNOSTICS_CSS))
        val popup = hover.attach(editor) { providers }
        val quickFixes = SourceQuickFixes(editor, runner)
        return object : AttachedDiagnostics {
            override fun fileChanged() = runner.fileChanged()

            override fun menuItems() = quickFixes.menuItems()

            override fun close() {
                popup.close()
                quickFixes.close()
                owner.close()
                runner.close()
                gutter.show(null)
                stylesheet.close()
            }
        }
    }
}
