package dev.sluide.ide.codeintelligence

import dev.sluide.codeintelligence.StatusAction
import dev.sluide.codeintelligence.showSourceChooser
import dev.sluide.fileviewers.ExtensibleCodeEditor
import dev.sluide.jsonschema.SchemaChoice
import dev.sluide.jsonschema.SchemaRef
import java.nio.file.Path

/**
 * The entries Choose Schema… and Open Schema of the schema status menu (ADR 0200), for [JsonYamlSchemaStatus]'s
 * `moreActions`. A choice is set for the file and its sources run again through [refresh] (any thread).
 */
internal class SchemaActions(
    private val schemas: JsonSchemas,
    private val opener: SchemaOpener,
    private val refresh: (Path) -> Unit,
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

    /** Opens the chooser at [editor], [choice] selected; FX thread. */
    private fun choose(
        file: Path,
        choice: SchemaChoice?,
        editor: ExtensibleCodeEditor,
    ) {
        val items = schemaChooserItems(schemas.catalog, schemas.store::isAvailable)
        val current = choice?.ref?.id
        val selected = items.indexOfFirst { it.ref.id == current }.takeIf { it >= 0 }
        showSourceChooser(editor, items.map { it.choice }, selected, "No schemas") { index ->
            schemas.choices.set(file, SchemaChoice(items[index].ref))
            refresh(file)
        }
    }
}
