package dev.sluide.editors.core

import javafx.beans.binding.Bindings
import javafx.beans.property.ReadOnlyBooleanProperty
import javafx.beans.property.ReadOnlyBooleanWrapper
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.MenuButton
import javafx.scene.control.RadioMenuItem
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToggleGroup
import javafx.scene.layout.HBox
import javafx.scene.layout.Region

/**
 * A feature group of a [WrappingToolbar] (ADR 0207): one unit that wraps as a whole, set apart from its neighbours by
 * the toolbar's group gap and a divider. Its nodes are about 2 px apart, a [toolbarSubgroup] 6 px from its neighbours.
 * It shows either its [full] nodes or, while [compactProperty] is set, its [compact] ones; a group without compact
 * nodes is always full. Only the [WrappingToolbar] holding the group sets it, lowest [compactRank] first, when the
 * toolbar does not fit on one row; elsewhere the group is full. Both forms stay in the scene, in two inner containers
 * of which the group toggles `visible` and `managed`; the callers' nodes keep their own (callers bind them, e.g. to
 * hide a control in Source). A form without a managed node takes no room in the toolbar and gets no divider; a group
 * whose full form has none is a hidden feature and is never compacted, so neither form takes room. FX thread.
 */
class ToolbarGroup(
    full: List<Node>,
    compact: List<Node> = emptyList(),
    val compactRank: Int = Rank.NONE,
) : Region() {
    private val compactWrapper = ReadOnlyBooleanWrapper(this, "compact", false)

    /** Whether the group shows its compact form; written only by the [WrappingToolbar] holding it. */
    val compactProperty: ReadOnlyBooleanProperty = compactWrapper.readOnlyProperty

    private val fullForm = GroupForm(full, "toolbar-group-full")
    private val compactForm = GroupForm(compact, "toolbar-group-compact")

    /** Whether the group has compact nodes, so that the toolbar may compact it. */
    internal val hasCompactForm: Boolean = compact.isNotEmpty()

    /** The full nodes, in order. */
    internal val fullNodes: List<Node> get() = fullForm.childrenUnmodifiable

    /** The compact nodes, in order. */
    internal val compactNodes: List<Node> get() = compactForm.childrenUnmodifiable

    init {
        styleClass += STYLE_CLASS
        children.setAll(fullForm, compactForm)
        compactWrapper.subscribe { compacted ->
            fullForm.shown(!compacted)
            compactForm.shown(compacted)
        }
        parentProperty().subscribe { parent -> if (parent !is WrappingToolbar) compactWrapper.set(false) }
    }

    internal fun setCompact(compacted: Boolean) = compactWrapper.set(compacted)

    /** The width of the group showing its compact or full form, insets included. */
    internal fun formWidth(compacted: Boolean): Double =
        snappedLeftInset() + snappedRightInset() + form(compacted).prefWidth(-1.0)

    /** The height of the group showing its compact or full form, insets included. */
    internal fun formHeight(compacted: Boolean): Double =
        snappedTopInset() + snappedBottomInset() + form(compacted).prefHeight(-1.0)

    /** Whether the compact or full form has no managed node, so it takes no room. */
    internal fun formEmpty(compacted: Boolean): Boolean = form(compacted).childrenUnmodifiable.none { it.isManaged }

    private fun form(compacted: Boolean) = if (compacted) compactForm else fullForm

    private val shown get() = form(compactWrapper.get())

    override fun computeMinWidth(height: Double): Double = computePrefWidth(height)

    override fun computePrefWidth(height: Double): Double = formWidth(compactWrapper.get())

    override fun computeMinHeight(width: Double): Double = computePrefHeight(width)

    override fun computePrefHeight(width: Double): Double = formHeight(compactWrapper.get())

    override fun computeMaxHeight(width: Double): Double = computePrefHeight(width)

    override fun layoutChildren() {
        shown.resizeRelocate(
            snappedLeftInset(),
            snappedTopInset(),
            width - snappedLeftInset() - snappedRightInset(),
            height - snappedTopInset() - snappedBottomInset(),
        )
    }

    /** The compact ranks of the features (ADR 0207): the lower, the earlier a group is compacted. */
    object Rank {
        const val READ_ALOUD = 10
        const val EDITING = 20
        const val ZOOM = 30
        const val MODES = 40

        /** Compacted last, after every ranked group. */
        const val NONE = Int.MAX_VALUE
    }

    internal companion object {
        const val STYLE_CLASS = "toolbar-group"
        const val SUBGROUP_STYLE_CLASS = "toolbar-subgroup"

        /** The distance between the nodes of a group, and within a subgroup. */
        const val NODE_GAP = 2.0

        /** The distance between a subgroup and its neighbours in a group. */
        const val SUBGROUP_GAP = 6.0
    }
}

/** A part of a [ToolbarGroup] (the editing group's inline styles, headings, lists, insert): 6 px from its neighbours. */
fun toolbarSubgroup(vararg nodes: Node): HBox =
    HBox(ToolbarGroup.NODE_GAP, *nodes).apply {
        styleClass += ToolbarGroup.SUBGROUP_STYLE_CLASS
        alignment = Pos.CENTER_LEFT
    }

/**
 * The compact form of one toggle group's [toggles] (the mode toggles, ADR 0207): a non-focus-traversable dropdown that
 * reads the selected toggle's text, with one radio item per toggle. Choosing an item selects its toggle; selecting a
 * toggle selects its item. No accelerators, so no key fires twice.
 */
fun toggleMenu(toggles: List<ToggleButton>): MenuButton {
    val items = ToggleGroup()
    val menu =
        MenuButton().apply {
            styleClass += "toggle-menu"
            isFocusTraversable = false
        }
    for (toggle in toggles) {
        menu.items +=
            RadioMenuItem().apply {
                textProperty().bind(toggle.textProperty())
                toggleGroup = items
                selectedProperty().subscribe { selected -> if (selected) toggle.isSelected = true }
                toggle.selectedProperty().subscribe { selected -> isSelected = selected }
            }
    }
    val observed = toggles.flatMap { listOf(it.selectedProperty(), it.textProperty()) }.toTypedArray()
    menu.textProperty().bind(
        Bindings.createStringBinding({ toggles.firstOrNull { it.isSelected }?.text.orEmpty() }, *observed),
    )
    return menu
}

/** The mode toggles as a group whose compact form is their [toggleMenu], compacted last ([ToolbarGroup.Rank.MODES]). */
fun modeGroup(toggles: List<ToggleButton>): ToolbarGroup =
    ToolbarGroup(toggles, listOf(toggleMenu(toggles)), ToolbarGroup.Rank.MODES)

/**
 * The x of each of a group's nodes, [widths] wide, from the first node's left edge: [gap] apart, [subgroupGap] where one
 * of the two neighbours is a subgroup.
 */
internal fun groupOffsets(
    widths: List<Double>,
    subgroups: List<Boolean>,
    gap: Double,
    subgroupGap: Double,
): List<Double> {
    var end = 0.0
    return widths.indices.map { index ->
        val x = if (index == 0) 0.0 else end + if (subgroups[index] || subgroups[index - 1]) subgroupGap else gap
        end = x + widths[index]
        x
    }
}

/** One form of a [ToolbarGroup]: its managed nodes in a row at their preferred widths, centred vertically. */
private class GroupForm(
    nodes: List<Node>,
    styleClass: String,
) : Region() {
    init {
        this.styleClass += styleClass
        children.setAll(nodes)
    }

    /**
     * A hidden form is unmanaged, so JavaFX would not pass its layout requests on; the toolbar measures both forms and
     * must hear when one changes (the zoom hidden in Source while the group shows its compact form).
     */
    override fun requestLayout() {
        super.requestLayout()
        if (!isManaged) parent?.requestLayout()
    }

    private fun managed() = children.filter { it.isManaged }

    private fun offsets(nodes: List<Node>) =
        groupOffsets(
            nodes.map { snapSizeX(it.prefWidth(-1.0)) },
            nodes.map { ToolbarGroup.SUBGROUP_STYLE_CLASS in it.styleClass },
            ToolbarGroup.NODE_GAP,
            ToolbarGroup.SUBGROUP_GAP,
        )

    override fun computePrefWidth(height: Double): Double {
        val nodes = managed()
        val content = nodes.lastOrNull()?.let { offsets(nodes).last() + snapSizeX(it.prefWidth(-1.0)) } ?: 0.0
        return snappedLeftInset() + snappedRightInset() + content
    }

    override fun computePrefHeight(width: Double): Double =
        snappedTopInset() + snappedBottomInset() + (managed().maxOfOrNull { snapSizeY(it.prefHeight(-1.0)) } ?: 0.0)

    override fun layoutChildren() {
        val nodes = managed()
        val inner = height - snappedTopInset() - snappedBottomInset()
        for ((node, x) in nodes.zip(offsets(nodes))) {
            val nodeWidth = snapSizeX(node.prefWidth(-1.0))
            val nodeHeight =
                snapSizeY(inner.coerceAtMost(node.maxHeight(nodeWidth)).coerceAtLeast(node.minHeight(nodeWidth)))
            node.resizeRelocate(
                snapPositionX(snappedLeftInset() + x),
                snapPositionY(snappedTopInset() + (inner - nodeHeight) / 2),
                nodeWidth,
                nodeHeight,
            )
        }
    }
}

/** Shows or hides a form; it keeps its place in the scene, so its width is still measured with CSS applied. */
private fun Region.shown(shown: Boolean) {
    isVisible = shown
    isManaged = shown
}
