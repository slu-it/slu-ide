package dev.sluide.ide.codeintelligence

import dev.sluide.codeintelligence.SourceBanner
import dev.sluide.codeintelligence.SourceStatus
import dev.sluide.codeintelligence.StatusAction
import dev.sluide.codeintelligence.StatusSource
import dev.sluide.jsonschema.DocumentHints
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import java.net.URI
import java.net.URISyntaxException
import java.nio.file.Path

/**
 * The schema status of JSON and YAML editors (ADR 0200): the label with the schema's name, a menu to turn schemas off
 * or back to automatic, and the banner that offers the download of a schema that is not here yet. [refresh] runs the
 * sources of a file again; it may be called from any thread. [moreActions] gives the menu entries that come before
 * the ones here (the chooser and Open Schema of the schema UI), for the file and its schemas.
 */
internal class JsonYamlSchemaStatus(
    private val schemas: JsonSchemas,
    private val projectFolder: () -> Path?,
    private val refresh: (Path) -> Unit,
    private val moreActions: (Path, List<SchemaRef>) -> List<StatusAction> = { _, _ -> emptyList() },
) : StatusSource {
    override fun status(
        file: Path,
        text: String,
        cancelled: () -> Boolean,
    ): SourceStatus? {
        val choice = schemas.choices[file]
        val large = text.length > SCHEMA_TEXT_LIMIT
        val refs = if (large) tooLarge(file, text) else refsOf(file, text, cancelled)
        val found = refs.filterNotNull().distinctBy { it.id }
        if (found.isEmpty()) {
            return choice?.let { SourceStatus(OFF_LABEL, OFF_TOOLTIP, menu(file, found, choice), null) }
        }
        val label =
            "Schema: ${found.first().name}" +
                (if (found.size > 1) " +${found.size - 1}" else "") +
                (if (large) " (not checked: file too large)" else "")
        val tooltip = found.joinToString("\n") { "${it.name} (${originOf(it)})" }
        return SourceStatus(label, tooltip, menu(file, found, choice), banner(file, found))
    }

    /** Too large to read a tree: the file's name, modeline and choice still decide. */
    private fun tooLarge(
        file: Path,
        text: String,
    ) = schemas.schemasForHints(file, text, listOf(DocumentHints(null, null, null)), projectFolder())

    /** From the tree, or from the text itself while it has none (a syntax error while typing). */
    private fun refsOf(
        file: Path,
        text: String,
        cancelled: () -> Boolean,
    ): List<SchemaRef?> {
        val docs = schemaTrees(file, text, cancelled)
        return if (docs.isEmpty()) {
            schemas.schemasWithoutTree(file, text, projectFolder())
        } else {
            schemas.schemasFor(file, text, docs, projectFolder())
        }
    }

    private fun menu(
        file: Path,
        found: List<SchemaRef>,
        choice: SchemaChoice?,
    ): List<StatusAction> {
        val off = choice != null && choice.ref == null
        return moreActions(file, found) +
            listOfNotNull(
                if (off) null else StatusAction("No Schema") { setChoice(file, SchemaChoice(null)) },
                if (choice == null) null else StatusAction("Use Automatic") { setChoice(file, null) },
            )
    }

    private fun setChoice(
        file: Path,
        choice: SchemaChoice?,
    ) {
        schemas.choices.set(file, choice)
        refresh(file)
    }

    private fun banner(
        file: Path,
        found: List<SchemaRef>,
    ): SourceBanner? {
        val ref = found.firstOrNull { it.source == SchemaOrigin.NOT_AVAILABLE } ?: return null
        val download = StatusAction("Download") { startDownload(file, ref) }
        return when (val state = schemas.downloads.stateOf(ref)) {
            DownloadState.Running -> {
                SourceBanner("Downloading the JSON Schema for ${ref.name}…", emptyList())
            }

            is DownloadState.Failed -> {
                SourceBanner(state.message, listOf(StatusAction("Retry") { startDownload(file, ref) }))
            }

            null -> {
                val offer = "The JSON Schema for ${ref.name} is on ${hostOf(ref)}."
                SourceBanner(offer, listOf(download, StatusAction("No Schema") { setChoice(file, SchemaChoice(null)) }))
            }
        }
    }

    private fun startDownload(
        file: Path,
        ref: SchemaRef,
    ) {
        schemas.downloads.start(ref) { refresh(file) }
        refresh(file)
    }

    /** The host of the schema's address, never the address itself: it can carry credentials. */
    private fun hostOf(ref: SchemaRef): String {
        val host =
            try {
                ref.url?.let { URI(it).host }
            } catch (_: URISyntaxException) {
                null
            }
        return host ?: "a remote host"
    }

    private fun originOf(ref: SchemaRef): String =
        when (ref.source) {
            SchemaOrigin.BUNDLED -> "bundled"
            SchemaOrigin.DOWNLOADED -> "downloaded"
            SchemaOrigin.LOCAL_FILE -> "local file"
            SchemaOrigin.NOT_AVAILABLE -> "not downloaded"
        }

    private companion object {
        const val OFF_LABEL = "Schema: none"
        const val OFF_TOOLTIP = "Schemas are turned off for this file."
    }
}
