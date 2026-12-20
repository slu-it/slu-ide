package dev.sluide.rusttests

import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.rusttests.editor.RUST_ANALYZER_ID
import dev.sluide.rusttests.editor.RunnablesFeature
import dev.sluide.rusttests.editor.RustEditors
import dev.sluide.rusttests.editor.RustTestsExtension
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The Rust editors' test runs, added to the window's code intelligence (ADR 0217): rust-analyzer's runnables as a
 * binding feature of its bindings, and an editor extension that shows them as ▶ in the gutter and as context menu items,
 * with "Run Tests in File". Every run goes through the [launcher], from the side of the editor's tab ([RustTests.sideOf]).
 * The handle takes the binding feature away; the editors keep their column (columns cannot be removed), empty.
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class RustTestsContribution(
    private val tests: RustTests,
    private val launcher: RustTestLauncher,
) : IntelligenceContribution {
    override fun contribute(window: IntelligenceWindow): AutoCloseable {
        val editors = RustEditors()
        window.addEditorExtension(
            RustTestsExtension(
                editors,
                tests::appliesTo,
                { file -> launcher.launch(file, tests.sideOf(file)) },
                { file, runnable -> launcher.launch(file, runnable, tests.sideOf(file)) },
            ),
        )
        return window.intelligence.addBindingFeature(RUST_ANALYZER_ID, RunnablesFeature(editors))
    }
}
