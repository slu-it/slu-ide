package dev.sluide.editors.intelligence.ui

import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.ListView
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCodeCombination
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox

/** How a [CaretPopup] shows one item: its [label], a muted [secondary] text at the right, and an [icon] before it. */
internal data class PopupCell(
    val label: String,
    val secondary: String? = null,
    /** A new node for each call: a node shows in one cell only. */
    val icon: Node? = null,
    /** The nesting level, shown as indentation (the search popup's file structure). */
    val indent: Int = 0,
)

/**
 * A list popup at a place in an editor's text (ADR 0145), for completion, choosers and usages: below the anchor, above
 * it when it does not fit the screen. The focus stays in the editor: while it shows, Up/Down (wrapping), PageUp/PageDown,
 * Home/End choose the item, Enter (and Tab if [acceptTab]) takes it, Escape closes, all through the editor's key
 * bindings, which come before the editor's own keys. A click selects, a double-click takes. [items][setItems] may change
 * while it shows (an item the user chose, by a key or a click, stays selected if it is still there; otherwise the
 * first is selected, the best match); without items it shows [placeholder] ("Searching…", "No results"), wrapped onto
 * as many lines as its text needs. It hides on Escape, a click outside, when the editor loses the focus or scrolls, and
 * when its window moves or is minimized ([EditorPopupWindow]). FX thread.
 *
 * @param cell how an item shows.
 * @param onChoose gets the item taken, after the popup hid.
 * @param onTab gets the item taken with Tab instead of [onChoose] (completion replaces the whole word then).
 * @param detail what shows beside the list for the selected item (completion docs), `null` for nothing.
 * @param visibleRows the list's height in rows, also a page for PageUp/PageDown.
 * @param listWidth the list's width; rows wider than it end their secondary text with "…" (no sideways scrolling).
 * @param choosable whether an item can be taken; Enter or a double-click on one that cannot does nothing (a disabled
 *   quick fix).
 * @param footer what shows under the list and the detail while there are items (the preview of the places of a
 *   list), hidden and not managed otherwise; the popup is placed again when it appears.
 */
internal class CaretPopup<T>(
    private val editor: ExtensibleCodeEditor,
    private val cell: (T) -> PopupCell,
    private val onChoose: (T) -> Unit,
    private val acceptTab: Boolean = true,
    private val detail: ((T) -> Node?)? = null,
    private val visibleRows: Int = 10,
    private val onTab: ((T) -> Unit)? = null,
    private val choosable: (T) -> Boolean = { true },
    private val listWidth: Double = LIST_WIDTH,
    private val footer: Node? = null,
) : AutoCloseable {
    /** The items and the selection. */
    val model = PopupListModel<T>()

    /**
     * Called, while the popup shows, after the selected item changed by a key, a click or [setItems] (`null` when the
     * items emptied), and with the selected item, if any, once when it shows; not for the same position after
     * [setItems] with `keepIndex`. The footer has its size by then (the window sizes to the scene when it shows and in
     * [setItems]).
     */
    var onSelected: (T?) -> Unit = {}

    /** Called after the popup hid, by any cause (also after a choice). */
    var onHidden: () -> Unit = {}

    /** Shown while there are no items. */
    var placeholder: String = "No results"
        set(value) {
            field = value
            placeholderLabel.text = value
        }

    // Lazy: unit tests build a popup without a toolkit.
    private val placeholderLabel by lazy {
        Label(placeholder).apply {
            styleClass += "caret-popup-placeholder"
            isWrapText = true
        }
    }

    private val window = EditorPopupWindow(editor) { hidden() }
    private var keyBindings: List<AutoCloseable> = emptyList()
    private var syncing = false

    private var listView: ListView<T>? = null
    private var detailPane: StackPane? = null
    private var root: Region? = null

    /** What [onSelected] was told last, since the popup showed. */
    private var told: T? = null
    private var toldIndex = -1

    /** Whether the popup shows. */
    val isShowing: Boolean get() = window.isShowing

    /** The selected item, `null` without items. */
    val selected: T? get() = model.selected

    /**
     * Shows the popup for the text [start, end) (the caret at [start] when equal), or moves it there; `false` if that
     * is not on screen. The key bindings are taken while it shows.
     */
    fun show(
        start: Int,
        end: Int = start,
    ): Boolean {
        val content = root ?: build()
        sync()
        val wasShowing = isShowing
        if (!window.show(content, start, end)) return false
        if (model.items.isEmpty()) {
            fitPlaceholder()
            window.relayout()
        }
        if (!wasShowing) keyBindings = bindKeys()
        tellSelection(byIndex = false)
        return true
    }

    /**
     * Replaces the items, keeping the selected one if the user chose it (a key, a click) and it is still there, else
     * selecting the first; a hide forgets the choice. With [keepIndex] the selected position stays (the same places in the
     * same order, only changed in their texts).
     */
    fun setItems(
        items: List<T>,
        keepIndex: Boolean = false,
    ) {
        model.setItems(items, keepIndex)
        sync()
        if (model.items.isEmpty()) fitPlaceholder()
        window.relayout()
        tellSelection(keepIndex)
    }

    /** Forgets what [onSelected] was told, so that the next [show] tells the selection again. */
    private fun forgetTold() {
        told = null
    }

    /** Tells [onSelected] the selected item if it changed (its position if [byIndex]) since last told. */
    private fun tellSelection(byIndex: Boolean) {
        if (!isShowing) return
        val item = model.selected
        val index = model.selectedIndex
        val changed = if (byIndex) index != toldIndex else item != told
        told = item
        toldIndex = index
        if (changed) onSelected(item)
    }

    /** Hides the popup. */
    fun hide() = window.hide()

    /** Hides the popup and lets go of the editor. */
    override fun close() = window.close()

    private fun hidden() {
        forgetTold()
        model.forgetChoice()
        keyBindings.forEach { it.close() }
        keyBindings = emptyList()
        onHidden()
    }

    private fun bindKeys(): List<AutoCloseable> {
        fun bind(
            code: KeyCode,
            action: () -> Boolean,
        ) = editor.addKeyBinding(KeyCodeCombination(code), first = true) { isShowing && action() }

        fun moving(change: () -> Unit): () -> Boolean =
            {
                if (model.items.isEmpty()) {
                    false
                } else {
                    change()
                    sync()
                    tellSelection(byIndex = false)
                    true
                }
            }
        return listOfNotNull(
            bind(KeyCode.UP, moving { model.move(-1) }),
            bind(KeyCode.DOWN, moving { model.move(1) }),
            bind(KeyCode.PAGE_UP, moving { model.page(-1, visibleRows) }),
            bind(KeyCode.PAGE_DOWN, moving { model.page(1, visibleRows) }),
            bind(KeyCode.HOME, moving { model.first() }),
            bind(KeyCode.END, moving { model.last() }),
            bind(KeyCode.ENTER) { choose() },
            if (acceptTab) bind(KeyCode.TAB) { choose(onTab ?: onChoose) } else null,
            bind(KeyCode.ESCAPE) {
                hide()
                true
            },
        )
    }

    /**
     * Takes the selected item: hides, then tells [chosen]; `false` without one, `true` and nothing else for one that
     * is not [choosable].
     */
    private fun choose(chosen: (T) -> Unit = onChoose): Boolean {
        val item = model.selected ?: return false
        if (!choosable(item)) return true
        hide()
        chosen(item)
        return true
    }

    private fun build(): Region {
        val list =
            ListView<T>().apply {
                styleClass += "caret-popup-list"
                isFocusTraversable = false
                placeholder = placeholderLabel
                setCellFactory { ItemCell() }
                fixedCellSize = ROW_HEIGHT
                prefWidth = listWidth
                selectionModel.selectedIndexProperty().subscribe { _, index ->
                    if (!syncing && index.toInt() >= 0) {
                        model.select(index.toInt())
                        showDetail()
                        tellSelection(byIndex = false)
                    }
                }
                addEventHandler(MouseEvent.MOUSE_CLICKED) { event ->
                    if (event.button == MouseButton.PRIMARY && event.clickCount == 2 && onFilledCell(event)) choose()
                }
            }
        listView = list
        val detailNode =
            StackPane().apply {
                styleClass += "caret-popup-detail"
                isVisible = false
                isManaged = false
            }
        detailPane = detailNode
        val row = HBox(list, detailNode).apply { alignment = Pos.TOP_LEFT }
        if (footer == null) return row.apply { styleClass += "caret-popup" }.also { root = it }
        return VBox(row, footer).apply { styleClass += "caret-popup" }.also { root = it }
    }

    /** Shows the model in the list: items, selection scrolled into view, the detail. */
    private fun sync() {
        val list = listView ?: return
        syncing = true
        try {
            if (list.items != model.items) list.items.setAll(model.items)
            footer?.let {
                it.isVisible = model.items.isNotEmpty()
                it.isManaged = model.items.isNotEmpty()
            }
            fitHeight(list)
            val index = model.selectedIndex
            if (index < 0) {
                list.selectionModel.clearSelection()
            } else {
                list.selectionModel.select(index)
                list.scrollTo((index - visibleRows / 2).coerceAtLeast(0))
            }
        } finally {
            syncing = false
        }
        showDetail()
    }

    /** The list's height: its rows, or for the placeholder at least one row. */
    private fun fitHeight(list: ListView<T>) {
        list.prefHeight = model.items.size.coerceIn(1, visibleRows) * ROW_HEIGHT + 2
    }

    /**
     * Sizes the empty list to the lines the placeholder wraps to in the list's width. The list is laid out first, so
     * that its skin has put the placeholder into the scene (it does not while there are items), and the label is
     * styled, for its padding and font count.
     */
    private fun fitPlaceholder() {
        val list = listView ?: return
        list.layout()
        placeholderLabel.applyCss()
        list.prefHeight = placeholderLabel.prefHeight(listWidth) + 2
    }

    private fun showDetail() {
        val pane = detailPane ?: return
        val node = model.selected?.let { item -> detail?.invoke(item) }
        if (node == null) {
            pane.children.clear()
        } else if (pane.children.singleOrNull() !== node) {
            noFocusTraversal(node)
            pane.children.setAll(node)
        }
        pane.isVisible = node != null
        pane.isManaged = node != null
    }

    private inner class ItemCell : ListCell<T>() {
        init {
            styleClass += "caret-popup-cell"
            // No width of its own: the cell takes the list's width, so a long row ends in "…" instead of a sideways
            // scroll bar that also hides the last row.
            prefWidth = 0.0
        }

        override fun updateItem(
            item: T?,
            empty: Boolean,
        ) {
            super.updateItem(item, empty)
            text = null
            graphic = if (empty || item == null) null else popupRow(cell(item))
        }
    }

    private companion object {
        const val ROW_HEIGHT = 24.0
        const val LIST_WIDTH = 360.0
    }
}

/** The row of a popup list ([CaretPopup], [SearchPopup]) for [shown]: icon, label, the secondary text at the right. */
internal fun popupRow(shown: PopupCell): HBox {
    val secondary =
        shown.secondary?.let {
            Label(it).apply {
                styleClass += "caret-popup-secondary"
                // Gives way first when the row is too narrow (ends in "…"); the label keeps its width, so a label wider
                // than the list is cut off at the edge.
                minWidth = 0.0
            }
        }
    return HBox(
        StackPane().apply {
            styleClass += "caret-popup-icon"
            shown.icon?.let { children += it }
        },
        Label(shown.label).apply {
            styleClass += "caret-popup-label"
            minWidth = Region.USE_PREF_SIZE
        },
        Region().apply { HBox.setHgrow(this, Priority.ALWAYS) },
        *listOfNotNull(secondary).toTypedArray(),
    ).apply {
        alignment = Pos.CENTER_LEFT
        styleClass += "caret-popup-row"
        if (shown.indent > 0) padding = Insets(0.0, 0.0, 0.0, shown.indent * INDENT_WIDTH)
    }
}

/** The indentation of one nesting level in a popup row ([PopupCell.indent]). */
private const val INDENT_WIDTH = 16.0

/** Whether [event] hit a cell with an item, not the empty space of a list. */
internal fun onFilledCell(event: MouseEvent): Boolean =
    generateSequence(event.target as? Node) { it.parent }.any { it is ListCell<*> && !it.isEmpty }
