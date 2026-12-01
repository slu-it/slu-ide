package dev.sluide.editors.jsonyaml

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.intelligence.IntelligenceContribution
import dev.sluide.editors.intelligence.IntelligenceWindow
import dev.sluide.editors.intelligence.addSymbolSource
import dev.sluide.editors.jsonyaml.schema.JsonSchemas
import dev.sluide.editors.jsonyaml.schema.JsonYamlSchemaCompletionSource
import dev.sluide.editors.jsonyaml.schema.JsonYamlSchemaHover
import dev.sluide.editors.jsonyaml.schema.JsonYamlSchemaStatus
import dev.sluide.editors.jsonyaml.schema.SchemaActions
import dev.sluide.editors.jsonyaml.schema.SchemaCopyExtension
import dev.sluide.editors.jsonyaml.schema.SchemaOpener
import dev.sluide.editors.jsonyaml.schema.SchemaUpdates
import dev.sluide.editors.jsonyaml.schema.schemaCompletions
import dev.sluide.editors.jsonyaml.schema.withSchemas
import dev.sluide.editors.jsonyaml.sources.YamlAnchorIndexCache
import dev.sluide.editors.jsonyaml.sources.YamlAnchorSymbols
import dev.sluide.editors.jsonyaml.sources.YamlCompletionSource
import dev.sluide.editors.jsonyaml.sources.YamlHover
import dev.sluide.editors.jsonyaml.sources.jsonDiagnosticsSource
import dev.sluide.editors.jsonyaml.sources.jsonFormatSource
import dev.sluide.editors.jsonyaml.sources.jsonKeyPathSource
import dev.sluide.editors.jsonyaml.sources.yamlDiagnosticsSource
import dev.sluide.editors.jsonyaml.sources.yamlFormatSource
import dev.sluide.editors.jsonyaml.sources.yamlKeyPathSource
import dev.sluide.jsonyaml.isYamlFile
import dev.sluide.jsonyaml.jsonDialectOf
import javafx.application.Platform
import org.springframework.context.annotation.Scope
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import java.io.IOException
import java.nio.file.Path

private val log = System.getLogger(JsonYamlContribution::class.java.name)

/**
 * The JSON and YAML code intelligence of one window: the live checks as diagnostics ([jsonDiagnosticsSource],
 * [yamlDiagnosticsSource], ADR 0196), the key path at the caret with Copy Path and Go to Path ([jsonKeyPathSource],
 * [yamlKeyPathSource], ADR 0197), Reformat, Minify and Sort Keys ([jsonFormatSource], [yamlFormatSource], ADR 0198).
 * The same editors also get the schema of their file from [JsonSchemas]: warnings merged into the diagnostics,
 * completion, hover and the status item with the download banner (ADR 0200). YAML editors also treat anchors and
 * aliases as symbols and show them in the hover and the completion ([YamlAnchorSymbols], [YamlHover],
 * [YamlCompletionSource], ADR 0201). Added to the window's intelligence as a contribution (ADR 0145 amendment).
 */
@Component
@Scope("window")
@Order(2)
class JsonYamlContribution(
    private val jsonSchemas: JsonSchemas,
    backgroundTasks: BackgroundTasks,
) : IntelligenceContribution {
    /** Opens the copies of Open Schema read-only; the window adds it to its code editors' extensions. */
    private val schemaCopyExtension: CodeEditorExtension = SchemaCopyExtension(jsonSchemas.copies)

    /** Code → Update Downloaded Schemas of the window. */
    val schemaUpdates = SchemaUpdates(jsonSchemas, backgroundTasks)

    /** The explorer moved or deleted [path]: the schema choices remembered below it are read again. */
    fun forgetSchemaChoices(path: Path) = jsonSchemas.choices.forgetUnder(path)

    override fun contribute(window: IntelligenceWindow): AutoCloseable {
        val intelligence = window.intelligence
        val folder = window.projectFolder
        // A download that ends in any window runs the sources of this window's open files again (a file with none of
        // ours attached has nothing to run): the schema may be here now for editors that did not click it.
        val downloadsEnded =
            jsonSchemas.onDownloaded {
                Platform.runLater { window.openPaths().forEach(intelligence::refreshSources) }
            }
        // The window's project folder counts for the schema choices of the files inside it (kept with that project), and
        // a choice made in any window runs the sources of the same file here.
        val projectFolderRegistered = jsonSchemas.addProjectFolder(folder)
        val choicesChanged =
            jsonSchemas.onChoiceChanged { file -> Platform.runLater { intelligence.refreshSources(file) } }
        window.addEditorExtension(schemaCopyExtension)

        // The live checks of JSON and YAML editors, wherever they open (previews' source, Compose, workflows, env files).
        // They also carry the schema warnings (ADR 0200).
        val anchorIndexes = YamlAnchorIndexCache()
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
        intelligence.addCompletionSource(json, JsonYamlSchemaCompletionSource(jsonSchemas, folder))
        // YAML adds the anchors after `*` in front of the schema's completion (ADR 0201): one source per file.
        intelligence.addCompletionSource(
            ::isYamlFile,
            YamlCompletionSource(anchorIndexes, folder) { file, text, caret, root ->
                schemaCompletions(jsonSchemas, file, text, caret, root)
            },
        )
        intelligence.addHoverSource(json, JsonYamlSchemaHover(jsonSchemas, folder))
        intelligence.addHoverSource(::isYamlFile, YamlHover(JsonYamlSchemaHover(jsonSchemas, folder), anchorIndexes))
        // YAML anchors and aliases: Go to Definition, Find Usages, occurrences and Rename (ADR 0201).
        intelligence.addSymbolSource(::isYamlFile, YamlAnchorSymbols(anchorIndexes))
        val refresh = { file: Path -> Platform.runLater { intelligence.refreshSources(file) } }
        val opener =
            SchemaOpener(
                jsonSchemas.store,
                jsonSchemas.copies,
                open = window.open,
                reload = { path ->
                    try {
                        window.viewOf(path)?.reload()
                    } catch (e: IOException) {
                        log.log(System.Logger.Level.WARNING, "Could not read $path again", e)
                    }
                },
            )
        val more = SchemaActions(jsonSchemas, opener)::actions
        intelligence.addStatusSource(json, JsonYamlSchemaStatus(jsonSchemas, folder, refresh, more))
        intelligence.addStatusSource(::isYamlFile, JsonYamlSchemaStatus(jsonSchemas, folder, refresh, more))
        return AutoCloseable {
            downloadsEnded.close()
            choicesChanged.close()
            projectFolderRegistered.close()
        }
    }
}
