package dev.sluide.cargo.view

import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.TextArea
import javafx.scene.control.TreeCell
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeView
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox

/**
 * The upper half of the Cargo side: the workspace's packages with their targets ([packageTree]), or a note
 * ([CargoNote]) with its links in their place. A double-click on a target or Enter runs its own run ([defaultRun]); a
 * row's context menu lists [menuEntries]. FX thread.
 */
internal class PackageTreePane {
    /** Runs what a row asked for. */
    var onRun: (CargoRun) -> Unit = {}

    /** The links of the notes. */
    var onLink: (NoteLink) -> Unit = {}

    val tree =
        TreeView<Any>(TreeItem()).apply {
            isShowRoot = false
            setCellFactory { RowCell() }
        }

    val stale =
        Label(STALE_NOTE).apply {
            styleClass += "cargo-stale"
            isWrapText = true
            isVisible = false
            isManaged = false
        }

    private val noteText = Label().apply { isWrapText = true }

    /**
     * The details of the shown note (cargo's output), which may run long: they can be selected, and scroll beyond the
     * area's preferred 10 rows, its height in the note's box (which does not grow it).
     */
    val details =
        TextArea().apply {
            styleClass += "cargo-note-details"
            isEditable = false
        }

    /** The links of the shown note, in its order. */
    val links = HBox().apply { styleClass += "cargo-note-links" }

    private val note =
        VBox(noteText, details, links).apply { styleClass += "cargo-note" }

    private val content = StackPane(tree)

    val node =
        VBox(stale, content).apply {
            VBox.setVgrow(content, Priority.ALWAYS)
            minHeight = 0.0
        }

    /** The note shown instead of the tree, if any. */
    var shownNote: CargoNote? = null
        private set

    /** The selected row: a [TreePackage], a [TreeTarget] or `null`. */
    val selectedRow: Any? get() = tree.selectionModel.selectedItem?.value

    init {
        // The tree's own behavior maps Enter and consumes it.
        tree.addEventHandler(KeyEvent.KEY_PRESSED) { event ->
            if (event.code == KeyCode.ENTER) defaultRun(selectedRow)?.let(onRun)
        }
    }

    /** Shows [packages] as the tree. */
    fun showPackages(packages: List<TreePackage>) {
        shownNote = null
        content.children.setAll(tree)
        tree.root.children.setAll(
            packages.map { pkg ->
                TreeItem<Any>(pkg).apply {
                    isExpanded = pkg.expanded
                    children.setAll(pkg.targets.map { TreeItem<Any>(it) })
                }
            },
        )
    }

    fun showNote(shown: CargoNote) {
        shownNote = shown
        details.text = shown.details.orEmpty()
        details.isVisible = shown.details != null
        details.isManaged = shown.details != null
        // The hidden rows are no longer what the toolbar acts on.
        tree.selectionModel.clearSelection()
        noteText.text = shown.text
        links.children.setAll(
            shown.links.map { link ->
                Button(link.text).apply { setOnAction { onLink(link) } }
            },
        )
        content.children.setAll(note)
    }

    fun showStale(shown: Boolean) {
        stale.isVisible = shown
        stale.isManaged = shown
    }

    /** A package by its label; a target by its kind, name and the features it needs, dimmed. */
    private inner class RowCell : TreeCell<Any>() {
        private val kind = Label().apply { styleClass += "cargo-target-kind" }
        private val name = Label()
        private val features = Label().apply { styleClass += "cargo-target-features" }
        private val box = HBox(kind, name, features).apply { styleClass += "cargo-target" }

        init {
            // Unconsumed: nothing above the view uses a double-click.
            setOnMouseClicked { event ->
                if (event.button == MouseButton.PRIMARY && event.clickCount == 2 && item is TreeTarget) {
                    defaultRun(item)?.let(onRun)
                }
            }
        }

        override fun updateItem(
            item: Any?,
            empty: Boolean,
        ) {
            super.updateItem(item, empty)
            text = null
            graphic = null
            // An empty cell's item is null.
            contextMenu = menu(item)
            when (item) {
                is TreePackage -> {
                    text = item.label
                }

                is TreeTarget -> {
                    kind.text = item.kind
                    name.text = item.target.name
                    features.text = item.features.orEmpty()
                    features.isVisible = item.features != null
                    features.isManaged = item.features != null
                    graphic = box
                }
            }
        }

        private fun menu(row: Any?): ContextMenu? =
            menuEntries(row)
                .takeIf { it.isNotEmpty() }
                ?.let { entries ->
                    ContextMenu(
                        *entries
                            .map { entry ->
                                if (entry == null) {
                                    SeparatorMenuItem()
                                } else {
                                    MenuItem(entry.label).apply { setOnAction { onRun(entry.run) } }
                                }
                            }.toTypedArray(),
                    )
                }
    }
}
