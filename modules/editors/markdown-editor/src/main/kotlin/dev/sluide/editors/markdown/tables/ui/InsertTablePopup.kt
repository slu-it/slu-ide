package dev.sluide.editors.markdown.tables.ui

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markdown.tables.newTable
import javafx.css.PseudoClass
import javafx.geometry.BoundingBox
import javafx.geometry.Bounds
import javafx.geometry.Point2D
import javafx.geometry.Rectangle2D
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.layout.GridPane
import javafx.scene.layout.Region
import javafx.scene.layout.VBox
import javafx.stage.Popup
import javafx.stage.Screen
import javafx.stage.Stage
import javafx.stage.Window
import javafx.util.Subscription

private val STYLESHEET =
    checkNotNull(InsertTablePopup::class.java.getResource("/dev/sluide/editors/markdown/insert-table.css"))
        .toExternalForm()

/** A square inside the size picked. */
private val CHOSEN = PseudoClass.getPseudoClass("chosen")

/**
 * The Insert Table hook (ADR 0206): opens the size grid for [editor] at [anchor] (the Table button, or the editor's
 * text area, then at the caret). Nothing opens while the editor cannot be edited or the anchor is in no shown window.
 */
internal fun showInsertTablePopup(
    editor: ExtensibleCodeEditor,
    anchor: Node,
) {
    if (editor.canApplyEdits) InsertTablePopup(editor).show(anchor)
}

/**
 * The Insert Table popup (ADR 0206): a grid of [TableSize.MAX] × [TableSize.MAX] squares in a plain [Popup] below its
 * anchor, with the size picked ("3 × 2", columns × body rows) and a hint. Unlike a caret popup it takes the focus, as
 * the rename field does (ADR 0149): JavaFX gives the owner window's keys to the popup's focus owner first, the grid.
 * The arrow keys and the pointer change the size; Enter or a click inserts the table at the caret ([newTable], one
 * undo step), Escape, a press outside, and the window moving, minimizing or losing the focus close it without; either
 * way the editor's text area gets the focus back. Every key goes no further than the popup. FX thread.
 */
internal class InsertTablePopup(
    private val editor: ExtensibleCodeEditor,
) {
    private lateinit var size: TableSize

    private val squares =
        (0 until TableSize.MAX).flatMap { row ->
            (0 until TableSize.MAX).map { column ->
                Region().apply {
                    styleClass += "insert-table-square"
                    GridPane.setConstraints(this, column, row)
                    setOnMouseEntered { pick(TableSize.upTo(column, row)) }
                    setOnMouseClicked { event ->
                        if (event.button == MouseButton.PRIMARY) {
                            pick(TableSize.upTo(column, row))
                            insert()
                        }
                    }
                }
            }
        }

    private val grid =
        GridPane().apply {
            styleClass += "insert-table-grid"
            children.setAll(squares)
        }

    private val sizeLabel = Label().apply { styleClass += "insert-table-size" }

    private val popup =
        Popup().apply {
            content.setAll(
                VBox(
                    grid,
                    sizeLabel,
                    Label("Columns × rows, under a header row").apply { styleClass += "insert-table-hint" },
                ).apply {
                    styleClass += "insert-table-popup"
                    stylesheets += STYLESHEET
                    addEventFilter(KeyEvent.KEY_PRESSED, ::key)
                    // Keys the popup leaves (Tab, letters, Shortcut+B) would go on to the editor beneath.
                    addEventHandler(KeyEvent.ANY) { it.consume() }
                },
            )
            isAutoHide = true
            consumeAutoHidingEvents = false
            // Escape is the popup's: it closes it and goes no further (an open find bar stays).
            isHideOnEscape = false
            setOnHidden { hidden() }
        }

    private lateinit var watches: List<Subscription>

    init {
        pick(TableSize.START)
    }

    /** Shows the popup at [anchor] in its window; nothing while that is not shown. */
    fun show(anchor: Node) {
        val owner = anchor.scene?.window?.takeIf { it.isShowing } ?: return
        val bounds = anchorBounds(anchor)
        // Shown first, so that it has its size; placed in the same pulse, before it is drawn.
        popup.show(owner)
        val screens = Screen.getScreens().map { it.bounds to it.visualBounds }
        val screen = visualBoundsAt(bounds, screens, Screen.getPrimary().visualBounds)
        val position = insertTablePopupPosition(bounds, popup.width, popup.height, screen)
        popup.x = position.x
        popup.y = position.y
        grid.requestFocus()
        watches = watch(owner)
    }

    /**
     * The screen bounds to show below: the anchor's, or when anchored at the editor's text area the caret's, and with the
     * caret out of view the text area's top left corner inside it.
     */
    private fun anchorBounds(anchor: Node): Bounds {
        // In a shown window, so on the screen.
        val bounds: Bounds = anchor.localToScreen(anchor.boundsInLocal)
        if (anchor !== editor.popupOwner) return bounds
        return editor.screenBounds(editor.caretOffset) ?: BoundingBox(bounds.minX, bounds.minY, 0.0, 0.0)
    }

    /** Changes only: a window that is not focused when the popup opens (no window manager) keeps it. */
    private fun watch(owner: Window): List<Subscription> =
        listOfNotNull(
            owner.xProperty().subscribe { _, _ -> popup.hide() },
            owner.yProperty().subscribe { _, _ -> popup.hide() },
            owner.focusedProperty().subscribe { _, focused -> if (!focused) popup.hide() },
            (owner as? Stage)?.iconifiedProperty()?.subscribe { _, iconified -> if (iconified) popup.hide() },
        )

    private fun pick(picked: TableSize) {
        size = picked
        sizeLabel.text = picked.label
        squares.forEach { square ->
            square.pseudoClassStateChanged(
                CHOSEN,
                picked.covers(GridPane.getColumnIndex(square), GridPane.getRowIndex(square)),
            )
        }
    }

    /** The popup's keys; the content's handler consumes them, so that none goes on to the editor. */
    private fun key(event: KeyEvent) {
        when (event.code) {
            KeyCode.ENTER -> insert()
            KeyCode.ESCAPE -> popup.hide()
            else -> pick(size.after(event.code))
        }
    }

    /** Closes the popup and inserts a table of the size picked at the caret. */
    private fun insert() {
        val picked = size
        popup.hide()
        val change = newTable(editor.text, editor.caretOffset, picked.rows, picked.columns)
        editor.applyEdits(change.edits, change.selection)
    }

    private fun hidden() {
        watches.forEach { it.unsubscribe() }
        editor.popupOwner?.requestFocus()
    }
}

/**
 * The visual bounds of the first of [screens] (each its bounds and visual bounds) that [anchor] lies on, as
 * `Screen.getScreensForRectangle` picks them, else [primary]'s.
 */
internal fun visualBoundsAt(
    anchor: Bounds,
    screens: List<Pair<Rectangle2D, Rectangle2D>>,
    primary: Rectangle2D,
): Rectangle2D =
    screens
        .firstOrNull { (bounds, _) ->
            bounds.intersects(anchor.minX, anchor.minY, anchor.width, anchor.height)
        }?.second
        ?: primary

/**
 * Where a popup of [width] × [height] goes for an [anchor] (screen coordinates) on [screen] (its visual bounds): below
 * the anchor at its left edge, above it when it fits there but not below (or has more room there), moved left to stay
 * on the screen but never past its left edge. A copy of editor-intelligence's `popupPosition`, which is internal to
 * that module.
 */
internal fun insertTablePopupPosition(
    anchor: Bounds,
    width: Double,
    height: Double,
    screen: Rectangle2D,
): Point2D {
    val roomBelow = screen.maxY - anchor.maxY
    val roomAbove = anchor.minY - screen.minY
    val above = height > roomBelow && (height <= roomAbove || roomAbove > roomBelow)
    val y = if (above) anchor.minY - height else anchor.maxY
    val x = anchor.minX.coerceAtMost(screen.maxX - width).coerceAtLeast(screen.minX)
    return Point2D(x, y)
}
