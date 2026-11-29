package dev.sluide.ide.codeintelligence

import dev.sluide.codeintelligence.CodeIntelligence
import dev.sluide.codeintelligence.InstallPrompts
import dev.sluide.editorarea.EditorArea
import dev.sluide.fileviewers.CodeEditorExtension
import dev.sluide.fileviewers.FileViewers
import dev.sluide.fileviewers.WindowServices
import dev.sluide.filewatcher.FileWatcher
import dev.sluide.httpclient.isHttpFile
import dev.sluide.ide.ProjectService
import dev.sluide.ide.WINDOW_SCOPE
import dev.sluide.jsonyaml.isYamlFile
import dev.sluide.jsonyaml.jsonDialectOf
import dev.sluide.languageservers.LanguageServerSpec
import dev.sluide.languageservers.LanguageServers
import dev.sluide.languageservers.TrustGate
import dev.sluide.librarycode.LibraryCodeSettings
import dev.sluide.projecttrust.ProjectTrust
import dev.sluide.settings.FontArea
import dev.sluide.settings.FontSettings
import dev.sluide.settings.FontSpec
import javafx.application.Platform
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * The language servers and the editors' code intelligence of one window (ADR 0142, ADR 0145): one server per language
 * spec (every `LanguageServerSpec` bean) for the window's project folder, started when a matching editor opens and
 * ended with the window (Spring closes window beans when the window's scope is destroyed, after
 * `MainWindow.dispose` closed the tabs). `.jsh` editors complete from the JShell of their view in [editorArea]
 * ([JShellCompletionSource], ADR 0145 amendment); `.http` and `.rest` editors complete from http-client's engine
 * ([HttpCompletionSource], ADR 0195). JSON and YAML editors show the live checks of json-yaml as diagnostics
 * ([jsonDiagnosticsSource], [yamlDiagnosticsSource], ADR 0196) and the key path at the caret with Copy Path and Go to
 * Path ([jsonKeyPathSource], [yamlKeyPathSource], ADR 0197), and Reformat, Minify and Sort Keys
 * ([jsonFormatSource], [yamlFormatSource], ADR 0198). The same editors also get the schema of their file from
 * [JsonSchemas]: warnings merged into the diagnostics, completion, hover and the status item with the download banner
 * (ADR 0200).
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
    jsonSchemas: JsonSchemas,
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

    /**
     * A download that ends in any window runs the sources of this window's open files again (a file with none of ours
     * attached has nothing to run): the schema may be here now for editors that did not click it. Ended with the
     * window.
     */
    private val downloadsEnded =
        jsonSchemas.onDownloaded {
            // A file with no source of ours attached has nothing to run again.
            Platform.runLater { editorArea.openPaths.forEach(intelligence::refreshSources) }
        }

    init {
        // The completion of `.jsh` editors, from the JShell view of their file; intelligence.close() ends it too.
        intelligence.addCompletionSource(::isJShellFile, JShellCompletionSource(editorArea::viewOf))
        // The completion of `.http` and `.rest` editors, from http-client's engine and the project's environment files.
        intelligence.addCompletionSource(::isHttpFile, HttpCompletionSource { projectService.projectFolder.get() })
        // The live checks of JSON and YAML editors, wherever they open (previews' source, Compose, workflows, env files).
        // They also carry the schema warnings (ADR 0200).
        val folder = { projectService.projectFolder.get() }
        intelligence.addDiagnosticsSource(
            { jsonDialectOf(it) != null },
            "JSON",
            jsonDiagnosticsSource.withSchemas(jsonSchemas, folder),
        )
        intelligence.addDiagnosticsSource(::isYamlFile, "YAML", yamlDiagnosticsSource.withSchemas(jsonSchemas, folder))
        // The key paths of the same editors: status crumbs, Copy Path, Go to Path.
        intelligence.addKeyPathSource({ jsonDialectOf(it) != null }, "JSON", jsonKeyPathSource)
        intelligence.addKeyPathSource(::isYamlFile, "YAML", yamlKeyPathSource)
        // Reformat, Minify and Sort Keys of the same editors: context menu, Shortcut+Alt+L, Code menu.
        intelligence.addFormatSource({ jsonDialectOf(it) != null }, jsonFormatSource)
        intelligence.addFormatSource(::isYamlFile, yamlFormatSource)
        // Completion, hover and the status item with its download banner from the schema (ADR 0200).
        val json = { path: Path -> jsonDialectOf(path) != null }
        intelligence.addCompletionSource(json, JsonYamlSchemaCompletionSource(jsonSchemas, folder, false))
        intelligence.addCompletionSource(::isYamlFile, JsonYamlSchemaCompletionSource(jsonSchemas, folder, true))
        intelligence.addHoverSource(json, JsonYamlSchemaHover(jsonSchemas, folder))
        intelligence.addHoverSource(::isYamlFile, JsonYamlSchemaHover(jsonSchemas, folder))
        val refresh = { file: Path -> Platform.runLater { intelligence.refreshSources(file) } }
        intelligence.addStatusSource(json, JsonYamlSchemaStatus(jsonSchemas, folder, refresh))
        intelligence.addStatusSource(::isYamlFile, JsonYamlSchemaStatus(jsonSchemas, folder, refresh))
    }

    /** The extension that binds the window's code editors to the servers. */
    val editorExtension: CodeEditorExtension get() = intelligence

    /** Registers the servers as a window service, for the views of other modules (ADR 0070). */
    fun register(services: WindowServices) = services.register(LanguageServers::class.java, languageServers)

    /** Unbinds the editors and ends the servers. */
    override fun close() {
        // Also ends the completion sources: closing the editors' attachments closes their source completions.
        downloadsEnded.close()
        intelligence.close()
        languageServers.close()
    }
}
