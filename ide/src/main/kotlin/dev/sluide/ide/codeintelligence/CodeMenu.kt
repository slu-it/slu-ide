package dev.sluide.ide.codeintelligence

import dev.sluide.cargo.versions.CrateVersionChecks
import dev.sluide.cargo.versions.isCargoToml
import dev.sluide.editors.intelligence.CodeIntelligence
import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.REFORMAT_KEYS
import dev.sluide.editors.jsonyaml.schema.SchemaUpdates
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.stage.Window

/**
 * The Code menu of the window (ADR 0198), after Navigate: Reformat File, Minify File, Sort Keys. They act on the
 * focused editor that has a format source offering the action. When the menu shows, each label is the editor's
 * ("Reformat Selection" with a selection) and the item is disabled without such an editor or when the file is
 * read-only. Reformat's key is the editors' own binding, which consumes the press, so the accelerator here runs only
 * where no such editor has the focus, and a press acts once. The items are enabled again when the menu hides, so that
 * the accelerator runs where no editor binding took the key (it then does nothing), as Go to JSON/YAML Path… does.
 * After a separator, Update Downloaded Schemas (ADR 0200, no key) starts [schemaUpdates] and is disabled while one runs;
 * its result shows in [owner]. Check Crate Versions (ADR 0216, no key) follows: when the menu shows it is enabled only
 * while the focused editor's file is named exactly `Cargo.toml` and no check runs, and starts [crateChecks] with that
 * editor's text.
 */
internal fun codeMenu(
    intelligence: CodeIntelligence,
    schemaUpdates: SchemaUpdates,
    crateChecks: CrateVersionChecks,
    owner: Window?,
): Menu {
    val actions =
        listOf(
            FormatAction.REFORMAT to MenuItem().apply { accelerator = REFORMAT_KEYS },
            FormatAction.MINIFY to MenuItem(),
            FormatAction.SORT_KEYS to MenuItem(),
        )
    for ((action, item) in actions) {
        item.text = intelligence.formatLabel(action)
        item.setOnAction { intelligence.format(action) }
    }
    val updateSchemas =
        MenuItem("Update Downloaded Schemas").apply {
            disableProperty().bind(schemaUpdates.running)
            setOnAction { schemaUpdates.start(owner) }
        }
    val checkCrates =
        MenuItem("Check Crate Versions").apply {
            isDisable = true
            setOnAction {
                intelligence.focusedEditor()?.let { editor ->
                    val file = editor.file.value
                    if (isCargoToml(file)) crateChecks.start(file, editor.text, owner)
                }
            }
        }
    val items = actions.map { it.second } + SeparatorMenuItem() + updateSchemas + checkCrates
    return Menu("Code", null, *items.toTypedArray()).apply {
        // The focus and the editor's selection are read when the menu opens.
        setOnShowing {
            for ((action, item) in actions) {
                item.text = intelligence.formatLabel(action)
                item.isDisable = intelligence.formatBlocker(action) != null
            }
            val editor = intelligence.focusedEditor()
            checkCrates.isDisable = editor == null || !isCargoToml(editor.file.value) || crateChecks.running.get()
        }
        setOnHidden { actions.forEach { it.second.isDisable = false } }
    }
}
