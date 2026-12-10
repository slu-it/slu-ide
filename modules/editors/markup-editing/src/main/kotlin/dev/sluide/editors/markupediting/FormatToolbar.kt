package dev.sluide.editors.markupediting

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.toolbarSubgroup
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.CustomMenuItem
import javafx.scene.control.Label
import javafx.scene.control.Menu
import javafx.scene.control.MenuButton
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.Tooltip
import javafx.scene.input.KeyCodeCombination
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import org.kordamp.ikonli.Ikon
import org.kordamp.ikonli.javafx.FontIcon

/** One action of a [FormatToolbar]: a button of the full form and an item of the Format menu, both made from this. */
class ToolbarSpec(
    val id: String,
    val icon: Ikon,
    val label: String,
    val key: KeyCodeCombination?,
    /** Whether the button and the item show: false while a hook they need is missing. */
    val shown: Boolean = true,
    /** Runs the action; the node it was started from anchors a popup. */
    val run: (anchor: Node) -> Unit,
)

/** One entry of the section dropdown (a Markdown heading level, an AsciiDoc section level), with its key if any. */
class SectionEntry(
    val label: String,
    val key: KeyCodeCombination?,
    val run: () -> Unit,
)

/**
 * The section dropdown of a [FormatToolbar]: [label] ("Heading", "Section"), the [entries] in order, and the keys' range
 * for the tooltip: [hintKey] is the key of the first level, [hintRange] what follows its modifiers (`1…6, 0`).
 */
class SectionSpec(
    val id: String,
    val label: String,
    val icon: Ikon,
    val entries: List<SectionEntry>,
    val hintKey: KeyCodeCombination,
    val hintRange: String,
)

/**
 * The toolbar item of a markup format's editing helpers (ADR 0207, 0212): one [group] of four subgroups, the [inline]
 * buttons | the section dropdown | the [lists] buttons | the [inserts], or, when the toolbar is too narrow, the
 * [formatButton], a "Format" dropdown (icon and text) with the same items. Buttons and dropdown never take the focus,
 * so that a click leaves it in the text, and are disabled while [editor] cannot be edited. An insert shows only while
 * its spec is [shown][ToolbarSpec.shown]. The group shows only while the editor shows its text. FX thread.
 */
class FormatToolbar(
    private val editor: ExtensibleCodeEditor,
    private val windows: Boolean,
    groupStyleClass: String,
    formatButtonId: String,
    formatIcon: Ikon,
    private val section: SectionSpec,
    private val inline: List<ToolbarSpec>,
    private val lists: List<ToolbarSpec>,
    private val inserts: List<ToolbarSpec>,
) {
    /** The rows of the Format menu, which all take the width of the widest. */
    private val rows = mutableListOf<FormatRow>()

    /** The compact form of the group: one Format dropdown, the anchor of a popup when opened from there. */
    val formatButton: MenuButton =
        MenuButton("Format", FontIcon(formatIcon)).apply {
            id = formatButtonId
            isFocusTraversable = false
            disableProperty().bind(editor.editableProperty.map { !it })
            items +=
                inline.map(::item) + SeparatorMenuItem() + sectionSubmenu() + SeparatorMenuItem() +
                lists.map(::item) + SeparatorMenuItem() + inserts.map(::item)
        }

    private fun sectionSubmenu() =
        Menu(section.label).apply {
            val sectionRows = mutableListOf<FormatRow>()
            items += section.entries.map { item(it.label, it.key, true, sectionRows, it.run) }
        }

    private fun item(spec: ToolbarSpec): MenuItem =
        item(spec.label, spec.key, spec.shown, rows) { spec.run(formatButton) }

    /**
     * A Format item with its key shown at the right edge as a label, not as an accelerator: a menu button's items
     * would put their accelerators on the scene, where the key would also work with the focus outside the text.
     * The editor's own key bindings take the keys.
     */
    private fun item(
        label: String,
        key: KeyCodeCombination?,
        shown: Boolean,
        rows: MutableList<FormatRow>,
        action: () -> Unit,
    ): MenuItem {
        val keyText = key?.let { EditingKeys.shownKey(it, windows) }?.displayText
        val content =
            FormatRow(rows, Label(label), Label(keyText).apply { styleClass += "format-key" }).also { rows += it }
        return CustomMenuItem(content).apply {
            text = label
            isVisible = shown
            setOnAction { action() }
        }
    }

    private val insertButtons = inserts.map(::button)

    /** The last insert's button (Table), the anchor of a popup when it is opened from here. */
    val lastInsertButton: Button = insertButtons.last()

    /** The whole toolbar item: the four subgroups, or the Format dropdown while the toolbar is too narrow. */
    val group: ToolbarGroup =
        ToolbarGroup(
            listOf(
                toolbarSubgroup(*inline.map(::button).toTypedArray()),
                toolbarSubgroup(sectionMenu()),
                toolbarSubgroup(*lists.map(::button).toTypedArray()),
                toolbarSubgroup(*insertButtons.toTypedArray()),
            ),
            listOf(formatButton),
            ToolbarGroup.Rank.EDITING,
        ).apply {
            styleClass += groupStyleClass
            // Items for editing the text go with the text: not in the preview-only mode of a preview view.
            visibleProperty().bind(editor.textShownProperty)
            managedProperty().bind(visibleProperty())
        }

    private fun sectionMenu() =
        MenuButton(null, FontIcon(section.icon)).apply {
            id = section.id
            accessibleText = section.label
            isFocusTraversable = false
            val key = EditingKeys.shownKey(section.hintKey, windows)
            tooltip =
                Tooltip(
                    if (key == null) {
                        section.label
                    } else {
                        "${section.label} (${key.displayText.dropLast(1)}${section.hintRange})"
                    },
                )
            items += section.entries.map { entry -> MenuItem(entry.label).apply { setOnAction { entry.run() } } }
            disableProperty().bind(editor.editableProperty.map { !it })
        }

    private fun button(spec: ToolbarSpec): Button =
        Button(null, FontIcon(spec.icon)).apply {
            id = spec.id
            accessibleText = spec.label
            isFocusTraversable = false
            val key = spec.key?.let { EditingKeys.shownKey(it, windows) }
            tooltip = Tooltip(if (key == null) spec.label else "${spec.label} (${key.displayText})")
            disableProperty().bind(editor.editableProperty.map { !it })
            setOnAction { spec.run(this) }
            isVisible = spec.shown
            isManaged = spec.shown
        }
}

/**
 * The content of a Format item: its label, then its key at the right edge (the "format-key" label is also what tests
 * read the key from). A menu sizes a custom item's content to its own preferred width, so every row of one menu
 * ([rows]) answers with the widest one's: the keys line up and a click anywhere along the row reaches it. A row that
 * was never shown has no styles or size yet, so it never is the widest.
 */
class FormatRow(
    private val rows: List<FormatRow>,
    label: Label,
    key: Label,
) : HBox(16.0, label, Region().apply { setHgrow(this, Priority.ALWAYS) }, key) {
    override fun computePrefWidth(height: Double): Double = rows.maxOf { it.ownPrefWidth(height) }

    private fun ownPrefWidth(height: Double) = super.computePrefWidth(height)
}
