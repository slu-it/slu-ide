package dev.sluide.editors.intelligence.workspace

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.InstallPrompts
import dev.sluide.editors.intelligence.binding.BindingFeature
import dev.sluide.editors.intelligence.binding.DocumentBinding
import dev.sluide.languageservers.EnvironmentProblem
import javafx.collections.ObservableSet
import javafx.geometry.Pos
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import java.nio.file.Path

/**
 * The environment banner of a bound editor (ADR 0151), looking like the server banners: the problem's message with
 * the action's button (Run uv sync), Not Now and Don't Ask Again (not for a problem that is not
 * [dismissible][EnvironmentProblem.dismissible]), above the text while there is a problem. A problem that differs from
 * the shown one only in its message changes the label's text in place. FX thread.
 */
internal class EnvironmentBanner(
    private val editor: ExtensibleCodeEditor,
    private val model: EnvironmentBannerModel,
) : AutoCloseable {
    private var handle: AutoCloseable? = null
    private var shown: EnvironmentProblem? = null
    private val subscription = model.problem.subscribe { problem -> render(problem) }

    private var label: Label? = null

    private fun render(problem: EnvironmentProblem?) {
        if (problem == shown) return
        val before = shown
        shown = problem
        // A message that changes by itself (a running clock) updates its label: a rebuilt banner loses a click and the hover.
        if (before != null && problem != null && before.copy(message = problem.message) == problem) {
            label?.text = problem.message
            return
        }
        handle?.close()
        handle = null
        if (problem == null) return
        val banner =
            HBox().apply {
                styleClass += listOf("editor-banner", "code-intelligence-banner")
                alignment = Pos.CENTER_LEFT
                id = "code-intelligence-environment"
            }
        val messageLabel =
            Label(problem.message).apply {
                isWrapText = true
                minWidth = 0.0
            }
        label = messageLabel
        banner.children +=
            listOf(messageLabel, Region().apply { HBox.setHgrow(this, Priority.ALWAYS) }) +
            problem.actions.mapIndexed { index, action ->
                button(action.label, "environment-action-$index") { model.run(action) }
            } +
            if (problem.dismissible) {
                listOf(
                    button("Not Now", "environment-not-now", model::notNow),
                    button("Don't Ask Again", "environment-dont-ask", model::dontAskAgain),
                )
            } else {
                emptyList()
            }
        handle = editor.addBanner(banner)
    }

    private fun button(
        label: String,
        id: String,
        action: () -> Unit,
    ) = Button(label).apply {
        this.id = "code-intelligence-$id"
        isFocusTraversable = false
        minWidth = Region.USE_PREF_SIZE
        setOnAction { action() }
    }

    override fun close() {
        subscription.unsubscribe()
        handle?.close()
        handle = null
        model.close()
    }
}

/**
 * The environment banner as a feature of every binding, with the window's Not Now ([notNow], by problem folder), the
 * user's Don't Ask Again ([prompts], id `<spec id>.environment`) and [runInTerminal] for the action's button.
 */
internal class EnvironmentBannerFeature(
    private val notNow: ObservableSet<Path>,
    private val prompts: InstallPrompts,
    private val runInTerminal: (folder: Path, name: String, command: String) -> Unit,
) : BindingFeature {
    override fun attach(binding: DocumentBinding): AutoCloseable {
        val session = binding.session
        val file = binding.file
        val spec = binding.spec
        val model =
            EnvironmentBannerModel(
                session.state,
                session.workspaceFolderOf(file),
                session.workspaceChanges,
                binding.editor.host.projectFolder,
                "${spec.id}.environment",
                notNow,
                prompts,
                { project -> spec.environmentProblem(file, project) },
                { session.gateOf(binding.file) },
                { target -> binding.editor.host.openFile(target) },
                runInTerminal,
            )
        return EnvironmentBanner(binding.editor, model)
    }
}
