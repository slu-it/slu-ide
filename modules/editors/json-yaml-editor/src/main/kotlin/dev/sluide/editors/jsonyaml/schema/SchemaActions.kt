package dev.sluide.editors.jsonyaml.schema

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.StatusAction
import dev.sluide.editors.intelligence.showSourceChooser
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaRef
import javafx.application.Platform
import java.nio.file.Path

/**
 * The entries Choose Schema… and Open Schema of the schema status menu (ADR 0200), for [JsonYamlSchemaStatus]'s
 * `moreActions`. A choice is set for the file; the window's listener for choices runs its sources again.
 */
internal class SchemaActions(
    private val schemas: JsonSchemas,
    private val opener: SchemaOpener,
    private val onFx: (Runnable) -> Unit = { Platform.runLater(it) },
    private val background: (Runnable) -> Unit = { Thread.startVirtualThread(it) },
) {
    /**
     * Choose Schema…, then Open Schema for each of [found] that can be read now. [choice] is the file's as the status
     * run read it; the chooser selects it. Off the FX thread.
     */
    fun actions(
        file: Path,
        found: List<SchemaRef>,
        choice: SchemaChoice?,
    ): List<StatusAction> {
        val several = found.size > 1
        val open =
            found.filter(schemas.store::isAvailable).map { ref ->
                StatusAction(if (several) "Open Schema: ${ref.name}" else "Open Schema") { opener.open(ref) }
            }
        return listOf(StatusAction("Choose Schema…") { choose(file, choice, it) }) + open
    }

    /**
     * Opens the chooser at [editor], [choice] selected. The rows ask about every catalog entry's cache file, and the
     * first ask reads the cache index: that runs on a virtual thread, the chooser opens on the FX thread. FX thread.
     */
    private fun choose(
        file: Path,
        choice: SchemaChoice?,
        editor: ExtensibleCodeEditor,
    ) = loadChooser(choice) { items, selected ->
        showSourceChooser(editor, items.map { it.choice }, selected, "No schemas") { index ->
            schemas.choices.set(file, SchemaChoice(items[index].ref))
        }
    }

    /** Builds the rows off the FX thread and hands them, with the index of [choice]'s row, to [show] on it. */
    internal fun loadChooser(
        choice: SchemaChoice?,
        show: (List<SchemaChooserItem>, Int?) -> Unit,
    ) {
        background {
            val items = schemaChooserItems(schemas.catalog, schemas.store::isAvailable)
            val current = choice?.ref?.id
            val selected = items.indexOfFirst { it.ref.id == current }.takeIf { it >= 0 }
            onFx { show(items, selected) }
        }
    }
}
