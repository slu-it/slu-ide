package dev.sluide.ide.codeintelligence

import dev.sluide.editors.area.EditorArea
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.InstallPrompts
import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceContributions
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.filewatcher.FileWatcher
import dev.sluide.ide.ProjectService
import dev.sluide.ide.WINDOW_SCOPE
import dev.sluide.languageservers.LanguageServerSpec
import dev.sluide.languageservers.LanguageServers
import dev.sluide.languageservers.TrustGate
import dev.sluide.librarycode.LibraryCodeSettings
import dev.sluide.projecttrust.ProjectTrust
import dev.sluide.settings.FontArea
import dev.sluide.settings.FontSettings
import dev.sluide.settings.FontSpec
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The language servers and the editors' code intelligence of one window (ADR 0142, ADR 0145): one server per language
 * spec (every `LanguageServerSpec` bean) for the window's project folder, started when a matching editor opens and
 * ended with the window (Spring closes window beans when the window's scope is destroyed, after
 * `MainWindow.dispose` closed the tabs). The sources of `.jsh`, `.http`, JSON and YAML editors and the extra editor
 * extensions come from the window's [IntelligenceContribution] beans, called once when this is built and ended before
 * the intelligence (ADR 0145 amendment).
 */
@Component
@Scope(WINDOW_SCOPE)
class CodeIntelligenceWiring(
    specs: List<LanguageServerSpec>,
    projectService: ProjectService,
    projectTrust: ProjectTrust,
    fileWatcher: FileWatcher,
    prompts: InstallPrompts,
    libraryCode: LibraryCodeSettings,
    fileViewers: FileViewers,
    fontSettings: FontSettings,
    editorArea: EditorArea,
    contributions: List<IntelligenceContribution>,
) : AutoCloseable {
    /** The window's servers; servers trust-gate on the window's project trust (ADR 0053). */
    val languageServers =
        LanguageServers(
            specs,
            projectFolder = { projectService.projectFolder.get() },
            trustGate = TrustGate { checkId, cancelled -> projectTrust.awaitAllows(checkId, cancelled) },
            fileWatcher = fileWatcher,
        )

    /** The code intelligence of the window's editors, also behind the Navigate menu (ADR 0146). */
    val intelligence =
        CodeIntelligence(
            languageServers,
            prompts,
            highlighter = fileViewers::highlighterFor,
            editorFont = fontSettings.font(FontArea.EDITOR).map(FontSpec::toCss),
            libraryReadOnly = libraryCode::currentReadOnly,
        )

    /** What the window's contributions added; ended before the intelligence. */
    private val contributed =
        IntelligenceContributions(contributions) { addEditorExtension ->
            IntelligenceWindow(
                intelligence,
                projectFolder = { projectService.projectFolder.get() },
                openPaths = { editorArea.openPaths },
                open = { editorArea.open(it) },
                viewOf = editorArea::viewOf,
                addEditorExtension = addEditorExtension,
            )
        }

    /** The extension that binds the window's code editors to the servers. */
    val editorExtension: CodeEditorExtension get() = intelligence

    /** The extensions the contributions added, in contribution order. */
    val contributedExtensions: List<CodeEditorExtension> get() = contributed.extensions

    /** Registers the servers as a window service, for the views of other modules (ADR 0070). */
    fun register(services: WindowServices) = services.register(LanguageServers::class.java, languageServers)

    /** Unbinds the editors and ends the servers. */
    override fun close() {
        contributed.close()
        // Also ends the completion sources: closing the editors' attachments closes their source completions.
        intelligence.close()
        languageServers.close()
    }
}
