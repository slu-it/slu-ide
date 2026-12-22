package dev.sluide.pythontests

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.pythontests.editor.PythonTestsExtension
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The Python editors' test runs, added to the window's code intelligence (ADR 0218): an editor extension that shows the
 * scanned tests and main blocks as ▶ in the gutter and as context menu items. It needs no language server. Every run goes
 * through the [launcher], from the side of the editor's tab ([PythonTests.sideOf]). The handle ends the scans; the
 * editors keep their column (columns cannot be removed).
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class PythonTestsContribution(
    private val tests: PythonTests,
    private val launcher: PythonTestLauncher,
) : IntelligenceContribution {
    override fun contribute(window: IntelligenceWindow): AutoCloseable {
        // One thread for the window's editors.
        val scans = NamedThreads.single("Python test scan")
        window.addEditorExtension(
            PythonTestsExtension(
                tests::appliesTo,
                tests::runsScript,
                { file -> launcher.launch(file, tests.sideOf(file)) },
                { file, runnable -> launcher.launch(file, runnable, tests.sideOf(file)) },
                scans,
            ),
        )
        return AutoCloseable { scans.shutdownNow() }
    }
}
