package dev.sluide.editors.area

import javafx.animation.Animation
import javafx.animation.KeyFrame
import javafx.animation.Timeline
import javafx.collections.ObservableSet
import javafx.collections.SetChangeListener
import javafx.css.PseudoClass
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuButton
import javafx.scene.control.MenuItem
import javafx.scene.control.Tooltip
import javafx.scene.layout.Pane
import javafx.scene.layout.Region
import javafx.scene.shape.Rectangle
import javafx.util.Duration

private val SELECTED: PseudoClass = PseudoClass.getPseudoClass("selected")

/** The style class of the selected header of the side that is not current while split. */
private const val MUTED = "editor-tab-muted"

/** The width of the insertion marker of [TabStrip.showInsertMarker]. */
private const val MARKER_WIDTH = 2.0

/** How often the row scrolls by one tab while a header is dragged beyond its edge. */
private val AUTO_SCROLL_INTERVAL: Duration = Duration.millis(300.0)

/**
 * The row of tab headers of one [side] above the editor content. When the headers do not fit, arrow buttons scroll the
 * row one tab at a time and a dropdown lists the tabs that are not completely visible. Dragging a header moves its
 * tab; dragging it beyond the edge of a row that does not fit scrolls the row.
 */
internal class TabStrip(
    private val editorTabs: EditorTabs,
    /** The side whose tabs the row shows. */
    private val side: Side,
    /** The tabs whose headers show the attention dot ([TabAttention]). */
    private val attention: ObservableSet<EditorTab>,
    /** Asked before tabs are closed, e.g. about unsaved changes or running programs; `true` closes them. */
    private val confirmClose: (tabs: List<EditorTab>) -> Boolean = { true },
    /** Selects a tab the user chose, by a click on its header or in the overflow menu; the editor area focuses it. */
    val choose: (EditorTab) -> Unit = editorTabs::select,
    /** Moves a tab to a side at an index of that side's row, e.g. by the context menu; the area focuses it. */
    private val moveTo: (EditorTab, Side, Int) -> Unit = { tab, to, index -> editorTabs.moveTo(tab, to, index) },
) : Region() {
    /** Where a dragged header can be dropped besides its own row: the other side's row or the right half of the area. */
    internal var drops: TabDropTargets = NoDropTargets

    private val viewport = Pane().apply { styleClass += "tab-viewport" }
    private val viewportClip = Rectangle()

    val scrollLeftButton = arrowButton("‹", "scroll-left") { scrollBy(-1) }
    val scrollRightButton = arrowButton("›", "scroll-right") { scrollBy(1) }
    val overflowMenu =
        MenuButton().apply {
            styleClass += "overflow-menu"
            isFocusTraversable = false
            setOnShowing { items.setAll(hiddenTabs().map(::menuItem)) }
        }

    /** Shows where a header dragged from another strip would be inserted (the drop position), see [showInsertMarker]. */
    private val insertMarker =
        Region().apply {
            styleClass += "tab-insert-marker"
            isManaged = false
            isMouseTransparent = true
            isVisible = false
        }

    private var headers: List<TabHeader> = emptyList()
    private var first = 0
    private var revealSelected = false
    private var overflow = TabOverflow(emptyList(), 0.0)

    /** The header being dragged, if any. */
    private var drag: Drag? = null
    private var autoScrollDirection = 0
    private val autoScroll =
        Timeline(KeyFrame(AUTO_SCROLL_INTERVAL, { scrollDuringDrag() })).apply { cycleCount = Animation.INDEFINITE }

    init {
        styleClass += "tab-strip"
        viewport.clip = viewportClip
        children.addAll(viewport, scrollLeftButton, scrollRightButton, overflowMenu, insertMarker)
        editorTabs.tabsOf(side).subscribe(::rebuildHeaders)
        editorTabs.selectedOf(side).subscribe { _ ->
            updateHeaderStates()
            revealSelected = true
            requestLayout()
        }
        editorTabs.current.subscribe { _ -> updateHeaderStates() }
        editorTabs.split.subscribe { _ -> updateHeaderStates() }
        attention.addListener(SetChangeListener { _ -> showAttention() })
    }

    private fun showAttention() = headers.forEach { it.showAttention(it.tab in attention) }

    private fun isInactive() = editorTabs.split.get() && editorTabs.current.get() != side

    /**
     * Marks the header of the side's selected tab: `:selected` on the current side (or without a split), the style
     * class [MUTED] on the other one. A style class, not a descendant selector, so that its dark rule applies only in
     * the dark theme (ADR 0009).
     */
    private fun updateHeaderStates() {
        val selected = editorTabs.selectedOf(side).get()
        val inactive = isInactive()
        headers.forEach { header ->
            val isSelected = header.tab === selected
            header.pseudoClassStateChanged(SELECTED, isSelected && !inactive)
            if (isSelected && inactive) {
                if (MUTED !in header.styleClass) header.styleClass += MUTED
            } else {
                header.styleClass -= MUTED
            }
        }
    }

    /** Tabs that are cut off or scrolled out of view, in tab order. */
    fun hiddenTabs(): List<EditorTab> = overflow.hidden(first).mapNotNull { headers.getOrNull(it)?.tab }

    /** Tabs that are completely visible, in tab order. */
    fun visibleTabs(): List<EditorTab> = overflow.visible(first).mapNotNull { headers.getOrNull(it)?.tab }

    /** Whether the scene point is over this strip. */
    fun rowContains(
        sceneX: Double,
        sceneY: Double,
    ): Boolean = sceneToLocal(sceneX, sceneY)?.let { layoutBounds.contains(it) } == true

    /** The index of this row at which a header dropped at [sceneX] is inserted, at the row's current scroll position. */
    fun insertIndexAt(sceneX: Double): Int = overflow.insertIndex(first, viewport.sceneToLocal(sceneX, 0.0).x)

    /** Shows the insertion marker at the gap before the tab at [index], or hides it for `null`. */
    fun showInsertMarker(index: Int?) {
        insertMarker.isVisible = index != null
        if (index == null) return
        val x = (overflow.offset(index) - overflow.offset(first)).coerceIn(0.0, viewport.width)
        insertMarker.resizeRelocate(
            viewport.layoutX + x - MARKER_WIDTH / 2,
            viewport.layoutY,
            MARKER_WIDTH,
            viewport.height,
        )
    }

    private fun rebuildHeaders() {
        val old = headers.associateBy { it.tab }
        headers = editorTabs.tabsOf(side).map { old[it] ?: TabHeader(it, this) }
        (old.values - headers.toSet()).forEach { it.dispose() }
        // The dragged tab was closed meanwhile, e.g. because its file was deleted.
        if (drag?.header?.let { it !in headers } == true) endDrag()
        updateHeaderStates()
        showAttention()
        // Only when tabs were opened or closed: a moved tab keeps its header in the scene, so a drag in progress keeps
        // getting the mouse events. The order of the children does not matter, layoutChildren places them.
        if (viewport.children.size != headers.size || !viewport.children.containsAll(headers)) {
            viewport.children.setAll(headers)
        }
        revealSelected = true
        requestLayout()
    }

    private fun scrollBy(tabs: Int) {
        first = overflow.clamp(first + tabs)
        requestLayout()
    }

    private fun menuItem(tab: EditorTab) =
        MenuItem(tab.title.value).apply {
            graphic = tab.icon()
            setOnAction { choose(tab) }
        }

    override fun computePrefHeight(width: Double): Double {
        val controls = listOf<Region>(scrollLeftButton, scrollRightButton, overflowMenu) + headers
        return insets.top + controls.maxOf { it.prefHeight(-1.0) } + insets.bottom
    }

    override fun computePrefWidth(height: Double): Double =
        insets.left + headers.sumOf { it.prefWidth(-1.0) } + insets.right

    override fun computeMinWidth(height: Double): Double = insets.left + insets.right

    override fun layoutChildren() {
        val top = insets.top
        val height = this.height - top - insets.bottom
        var left = insets.left
        var right = width - insets.right
        val widths = headers.map { snapSizeX(it.prefWidth(-1.0)) }

        val overflows = TabOverflow(widths, right - left).overflows
        for (control in listOf(scrollLeftButton, scrollRightButton, overflowMenu)) {
            control.isVisible = overflows
        }
        if (overflows) {
            val leftWidth = snapSizeX(scrollLeftButton.prefWidth(-1.0))
            scrollLeftButton.resizeRelocate(left, top, leftWidth, height)
            left += leftWidth
            val menuWidth = snapSizeX(overflowMenu.prefWidth(-1.0))
            right -= menuWidth
            overflowMenu.resizeRelocate(right, top, menuWidth, height)
            val rightWidth = snapSizeX(scrollRightButton.prefWidth(-1.0))
            right -= rightWidth
            scrollRightButton.resizeRelocate(right, top, rightWidth, height)
        }

        val viewportWidth = (right - left).coerceAtLeast(0.0)
        overflow = TabOverflow(widths, viewportWidth)
        first = overflow.clamp(first)
        // While dragging, the row scrolls only beyond its edges; the dropped tab is revealed when the drag ends.
        if (revealSelected && drag == null) {
            revealSelected = false
            val selected = headers.indexOfFirst { it.tab === editorTabs.selectedOf(side).get() }
            if (selected >= 0) first = overflow.reveal(selected, first)
        }
        scrollLeftButton.isDisable = first == 0
        scrollRightButton.isDisable = first >= overflow.maxFirst

        viewport.resizeRelocate(left, top, viewportWidth, height)
        viewportClip.width = viewportWidth
        viewportClip.height = height
        val offset = overflow.offset(first)
        var x = -offset
        headers.forEachIndexed { index, header ->
            val left = if (header === drag?.header) dragLeft(widths, viewportWidth) - offset else x
            header.resizeRelocate(left, 0.0, widths[index], height)
            x += widths[index]
        }
    }

    /**
     * A header being dragged: grabbed [grab] from its left edge, with the pointer at [pointer] in viewport
     * coordinates.
     */
    private class Drag(
        val header: TabHeader,
        val grab: Double,
    ) {
        var pointer = 0.0
    }

    private fun headerWidths(): List<Double> = headers.map { snapSizeX(it.prefWidth(-1.0)) }

    /**
     * Where the dragged header's left edge is, measured like [TabOverflow.offset]: under the pointer where it was
     * grabbed, but inside the viewport and not beyond the last tab.
     */
    private fun dragLeft(
        widths: List<Double>,
        viewportWidth: Double,
    ): Double {
        val drag = drag ?: return 0.0
        val offset = TabOverflow(widths, viewportWidth).offset(first)
        val width = widths[headers.indexOf(drag.header)]
        val max = minOf(offset + viewportWidth, widths.sum()) - width
        return (offset + drag.pointer - drag.grab).coerceAtMost(max).coerceAtLeast(offset)
    }

    /** Moves the dragged tab to where its header is now. */
    private fun followDrag() {
        val drag = drag ?: return
        val widths = headerWidths()
        val overflow = TabOverflow(widths, viewport.width)
        val index = overflow.dropIndex(headers.indexOf(drag.header), dragLeft(widths, viewport.width))
        if (index != editorTabs.tabsOf(side).indexOf(drag.header.tab)) editorTabs.move(drag.header.tab, index)
        requestLayout()
    }

    private fun startDrag(drag: Drag) {
        this.drag = drag
        drag.header.styleClass += "dragging"
        drag.header.viewOrder = -1.0
    }

    private fun dragTo(
        sceneX: Double,
        sceneY: Double,
    ) {
        val drag = drag ?: return
        drag.pointer = viewport.sceneToLocal(sceneX, 0.0).x
        if (drops.hover(drag.header.tab, side, sceneX, sceneY)) {
            // Over another row or zone: this row keeps its order and stops scrolling; the header stays clamped.
            autoScroll.stop()
            autoScrollDirection = 0
            requestLayout()
            return
        }
        followDrag()
        val direction =
            when {
                !overflow.overflows -> 0
                drag.pointer < 0 -> -1
                drag.pointer > viewport.width -> 1
                else -> 0
            }
        if (direction == autoScrollDirection) return
        autoScrollDirection = direction
        autoScroll.stop()
        if (direction != 0) {
            scrollDuringDrag()
            autoScroll.play()
        }
    }

    private fun scrollDuringDrag() {
        scrollBy(autoScrollDirection)
        // Scrolling has to show on the header's position before it decides where the tab goes.
        layout()
        followDrag()
    }

    private fun endDrag() {
        val drag = drag ?: return
        this.drag = null
        drops.clear()
        autoScroll.stop()
        autoScrollDirection = 0
        drag.header.styleClass -= "dragging"
        drag.header.viewOrder = 0.0
        revealSelected = true
        requestLayout()
    }

    private fun arrowButton(
        text: String,
        styleClass: String,
        action: () -> Unit,
    ) = Button(text).apply {
        this.styleClass += styleClass
        isFocusTraversable = false
        setOnAction { action() }
    }

    /** Closes [tab] as its close button and a middle click do. */
    fun closeTab(tab: EditorTab) = close(listOf(tab)) { editorTabs.close(tab) }

    fun createMenu(tab: EditorTab): ContextMenu = tabContextMenu(tab, side, editorTabs, menuHooks, ::close, moveTo)

    /** A header was dragged with the pointer at [sceneX], [sceneY]; [moved] once it is far enough to start a drag. */
    fun headerDragged(
        header: TabHeader,
        grab: Double,
        moved: Boolean,
        sceneX: Double,
        sceneY: Double,
    ) {
        // A header that was closed meanwhile still gets the gesture, but must not start a drag.
        if (header !in headers) return
        if (drag == null && moved) startDrag(Drag(header, grab))
        if (drag?.header === header) dragTo(sceneX, sceneY)
    }

    /** The primary button was released after a press on [header]; drops it if it was dragged. */
    fun headerReleased(
        header: TabHeader,
        sceneX: Double,
        sceneY: Double,
    ) {
        if (drag?.header !== header) return
        endDrag()
        drops.drop(header.tab, side, sceneX, sceneY)
    }

    /** Runs [action], which closes [tabs], unless closing them is not confirmed ([confirmClose]). */
    private fun close(
        tabs: List<EditorTab>,
        action: () -> Unit,
    ) {
        if (confirmClose(tabs)) action()
    }

    /** What the window offers in the context menus of the tabs. */
    val menuHooks = TabMenuHooks()

    /** The context menu of the header of [tab]. */
    fun contextMenuOf(tab: EditorTab): ContextMenu = headers.single { it.tab === tab }.menu

    /** The tooltip of the header of [tab]. */
    fun tooltipOf(tab: EditorTab): Tooltip = headers.single { it.tab === tab }.tooltip
}
