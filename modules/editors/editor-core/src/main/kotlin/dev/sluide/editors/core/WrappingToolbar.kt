package dev.sluide.editors.core

import javafx.collections.FXCollections
import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.css.CssMetaData
import javafx.css.PseudoClass
import javafx.css.StyleConverter
import javafx.css.Styleable
import javafx.css.StyleableDoubleProperty
import javafx.css.StyleableProperty
import javafx.geometry.Insets
import javafx.geometry.Orientation
import javafx.scene.Node
import javafx.scene.control.Separator
import javafx.scene.control.ToggleButton
import javafx.scene.layout.Region

/**
 * A toolbar at the top of a view that wraps instead of cutting off its right end when the view is narrower
 * (ADR 0135). It replaces an `HBox` with a growing spacer: [leading] holds the nodes before the spacer, [trailing] the
 * nodes after it. The trailing nodes stay at the right end of the first row; the leading nodes fill the first row up
 * to them and continue on further rows, left-aligned. Only when the trailing nodes alone are wider than the toolbar do
 * they wrap themselves, right-aligned, and the leading nodes fill the free space left of their last row and continue
 * below.
 *
 * Feature groups (ADR 0207): a [ToolbarGroup] is one unit that wraps as a whole. Two neighbours of a row of which one
 * is a group are [groupGap] (`-fx-group-gap`, 16) apart, with a toolbar-owned 1 px divider (style class
 * `toolbar-divider`, 60% of the row's height) in the middle of the gap; there is none at a row's start or end and none
 * between the two sides. When the toolbar does not fit on one row, the groups with a compact form show it, lowest
 * [ToolbarGroup.compactRank] first and one rank at a time, until it fits ([toolbarCompaction]); only when all of them
 * are compact do the rows wrap. The toolbar writes each group's compact state; a group whose full form has no managed
 * node takes no room and is never compacted.
 *
 * Every other node is a unit of its own (a nested `HBox` moves as one). Plain nodes on a row are [hgap] apart plus
 * their [margins][setMargin], as in an `HBox`, without a divider; a node starting a row drops its left margin. The two
 * sides are at least twice [hgap] and at least 12 px apart, and in a toolbar with groups at least [groupGap] (the side
 * gap replaces the first trailing node's left margin). A node belongs to at most one of [leading] and [trailing]:
 * remove it from one before adding it to the other. A [Separator] at a row's start or end takes no space and gets the
 * pseudo-class `row-edge`, which hides it. Rows are [vgap] apart, as tall as their tallest node, and centre their
 * nodes. Unmanaged nodes are skipped. Consecutive managed [ToggleButton]s of one non-null [ToggleGroup] in the same
 * list (grouped `RadioButton`s too) are one unit, also across unmanaged nodes between them: they wrap together, keep
 * [hgap] between them and, in a row too narrow for them, their preferred widths, so the toolbar clips them.
 *
 * The preferred width puts every unit in its full form on one row; the minimum width is the widest unit in its
 * narrowest form, so the toolbar never forces a wide view. The toolbar's user-agent stylesheet (`wrapping-toolbar.css`)
 * gives every button, toggle button, menu button, combo box and text field inside it one height of 24 px and the
 * shared button look. FX thread.
 */
class WrappingToolbar : Region() {
    /** The nodes at the left, before the old spacer; modifiable. */
    val leading: ObservableList<Node> = FXCollections.observableArrayList()

    /** The nodes at the right end of the first row, after the old spacer; modifiable. */
    val trailing: ObservableList<Node> = FXCollections.observableArrayList()

    private val hgapStyleable =
        object : StyleableDoubleProperty(0.0) {
            override fun invalidated() = requestLayout()

            override fun getBean() = this@WrappingToolbar

            override fun getName() = "hgap"

            override fun getCssMetaData(): CssMetaData<WrappingToolbar, Number> = HGAP
        }

    private val vgapStyleable =
        object : StyleableDoubleProperty(DEFAULT_VGAP) {
            override fun invalidated() = requestLayout()

            override fun getBean() = this@WrappingToolbar

            override fun getName() = "vgap"

            override fun getCssMetaData(): CssMetaData<WrappingToolbar, Number> = VGAP
        }

    /** The horizontal gap between the nodes of a row (CSS `-fx-hgap`, default 0). */
    fun hgapProperty(): StyleableDoubleProperty = hgapStyleable

    var hgap: Double
        get() = hgapStyleable.get()
        set(value) = hgapStyleable.set(value)

    /** The vertical gap between rows (CSS `-fx-vgap`, default 2). */
    fun vgapProperty(): StyleableDoubleProperty = vgapStyleable

    var vgap: Double
        get() = vgapStyleable.get()
        set(value) = vgapStyleable.set(value)

    private val groupGapStyleable =
        object : StyleableDoubleProperty(DEFAULT_GROUP_GAP) {
            override fun invalidated() = requestLayout()

            override fun getBean() = this@WrappingToolbar

            override fun getName() = "groupGap"

            override fun getCssMetaData(): CssMetaData<WrappingToolbar, Number> = GROUP_GAP
        }

    /**
     * The gap between two neighbours of a row of which one is a [ToolbarGroup], with a divider in its middle (CSS
     * `-fx-group-gap`, default 16; ADR 0207).
     */
    fun groupGapProperty(): StyleableDoubleProperty = groupGapStyleable

    var groupGap: Double
        get() = groupGapStyleable.get()
        set(value) = groupGapStyleable.set(value)

    /** The toolbar's own dividers, after [leading] and [trailing] in `children`: two per group, the unused hidden. */
    private val dividers = mutableListOf<Region>()

    init {
        styleClass += STYLE_CLASS
        val sync =
            ListChangeListener<Node> { change ->
                while (change.next()) change.removed.forEach { it.pseudoClassStateChanged(ROW_EDGE, false) }
                val wanted = 2 * (leading + trailing).count { it is ToolbarGroup }
                while (dividers.size < wanted) {
                    dividers +=
                        Region().apply {
                            styleClass += DIVIDER_STYLE_CLASS
                            isManaged = false
                            isVisible = false
                        }
                }
                while (dividers.size > wanted) dividers.removeAt(dividers.lastIndex)
                children.setAll(leading + trailing + dividers)
            }
        leading.addListener(sync)
        trailing.addListener(sync)
    }

    override fun getContentBias(): Orientation = Orientation.HORIZONTAL

    override fun getUserAgentStylesheet(): String = USER_AGENT_STYLESHEET

    override fun getCssMetaData(): List<CssMetaData<out Styleable, *>> = getClassCssMetaData()

    override fun computeMinWidth(height: Double): Double =
        snappedLeftInset() + snappedRightInset() +
            (
                // Each node alone (a toggle run is not shrunk, but the widest single node bounds it), in its
                // narrowest form: a group's compact one, a plain node's minimum width.
                (leading + trailing)
                    .filter { it.isManaged }
                    .map { node ->
                        entry(listOf(node)).narrowestWidth +
                            snapSpaceX((getMargin(node) ?: Insets.EMPTY).right)
                    }.maxOrNull() ?: 0.0
            )

    override fun computePrefWidth(height: Double): Double =
        snappedLeftInset() + snappedRightInset() +
            toolbarPrefWidth(
                runsOf(leading).mapNotNull { entry(it).full },
                runsOf(trailing).mapNotNull { entry(it).full },
                snapSpaceX(hgap),
                sideGap(),
                snapSpaceX(groupGap),
            )

    override fun computeMinHeight(width: Double): Double = computePrefHeight(width)

    override fun computePrefHeight(width: Double): Double {
        val outer = if (width < 0) prefWidth(-1.0) else width
        val rows = rowsFor(outer - snappedLeftInset() - snappedRightInset())
        return snappedTopInset() + snappedBottomInset() + rows.heights.sum() + rows.gaps()
    }

    override fun layoutChildren() {
        val left = snappedLeftInset()
        val rows = rowsFor(width - left - snappedRightInset())
        for (node in leading + trailing) if (node is ToolbarGroup) node.setCompact(node in rows.compacted)
        var y = snappedTopInset()
        val tops =
            rows.heights.map { height ->
                y.also { y += height + snapSpaceY(vgap) }
            }
        for ((index, divider) in dividers.withIndex()) {
            val place = rows.dividers.getOrNull(index)
            divider.isVisible = place != null
            if (place == null) continue
            val rowHeight = rows.heights[place.row]
            val dividerHeight = snapSizeY(rowHeight * DIVIDER_HEIGHT)
            val dividerWidth = snapSizeX(DIVIDER_WIDTH)
            divider.resizeRelocate(
                snapPositionX(left + place.x - dividerWidth / 2),
                snapPositionY(tops[place.row] + (rowHeight - dividerHeight) / 2),
                dividerWidth,
                dividerHeight,
            )
        }
        for ((node, place) in rows.placed) {
            val edge = node is Separator && !place.shown
            if (node.pseudoClassStates.contains(ROW_EDGE) != edge) {
                node.pseudoClassStateChanged(ROW_EDGE, edge)
                // Hidden in this pulse already, not only after the next CSS pass.
                node.applyCss()
            }
            val row = place.row.coerceAtMost(tops.lastIndex).coerceAtLeast(0)
            val top = tops.getOrElse(row) { snappedTopInset() }
            val rowHeight = rows.heights.getOrElse(row) { 0.0 }
            if (!place.shown) {
                node.resizeRelocate(snapPositionX(left + place.x), top, 0.0, rowHeight)
                continue
            }
            val margin = getMargin(node) ?: Insets.EMPTY
            val inner = rowHeight - margin.top - margin.bottom
            val height =
                snapSizeY(inner.coerceAtMost(node.maxHeight(place.width)).coerceAtLeast(node.minHeight(place.width)))
            val nodeY = top + margin.top + (inner - height) / 2
            node.resizeRelocate(snapPositionX(left + place.x), snapPositionY(nodeY), place.width, height)
        }
        // A group whose shown form has no managed node takes no room: it keeps no width from when it was shown.
        val placed = rows.placed.mapTo(HashSet()) { it.first }
        (leading + trailing).filterIsInstance<ToolbarGroup>().filter { it !in placed }.forEach { it.resize(0.0, 0.0) }
        children.filter { !it.isManaged }.forEach { it.pseudoClassStateChanged(ROW_EDGE, false) }
    }

    /**
     * The managed nodes that take room with their places, the height of each row, the dividers and the groups shown
     * compact, for an [available] content width.
     */
    private fun rowsFor(available: Double): LaidOut {
        val leadingRuns = runsOf(leading)
        val trailingRuns = runsOf(trailing)
        val leadingEntries = leadingRuns.map(::entry)
        val trailingEntries = trailingRuns.map(::entry)
        val hgapSnapped = snapSpaceX(hgap)
        val groupGapSnapped = snapSpaceX(groupGap)
        val compacted =
            toolbarCompaction(available, leadingEntries, trailingEntries, hgapSnapped, sideGap(), groupGapSnapped)

        fun shown(
            runs: List<List<Node>>,
            entries: List<ToolbarEntry>,
        ) = runs.zip(entries).mapNotNull { (run, entry) -> entry.form(compacted)?.let { run to it } }

        val left = shown(leadingRuns, leadingEntries)
        val right = shown(trailingRuns, trailingEntries)
        val rows =
            toolbarRows(
                available,
                left.map { it.second },
                right.map { it.second },
                hgapSnapped,
                sideGap(),
                groupGapSnapped,
            )
        val compactGroups =
            (leadingRuns + trailingRuns)
                .zip(leadingEntries + trailingEntries)
                .filter { (_, entry) -> entry in compacted }
                .mapNotNull { (run, _) -> run.single() as? ToolbarGroup }
                .toSet()
        val runPlaces = left.map { it.first }.zip(rows.leading) + right.map { it.first }.zip(rows.trailing)
        val placed =
            runPlaces.flatMap { (group, place) ->
                if (group.size == 1) {
                    listOf(group.single() to place)
                } else {
                    group.zip(offsets(group)).map { (node, offset) ->
                        node to place.copy(x = place.x + offset, width = snapSizeX(node.prefWidth(-1.0)))
                    }
                }
            }
        val heights = DoubleArray(rows.count)
        for ((node, place) in placed) {
            if (!place.shown) continue
            val margin = getMargin(node) ?: Insets.EMPTY
            // A group in the form chosen for this width, which it shows only once laid out.
            val height =
                if (node is ToolbarGroup) node.formHeight(node in compactGroups) else node.prefHeight(place.width)
            heights[place.row] = maxOf(heights[place.row], snapSizeY(height) + margin.top + margin.bottom)
        }
        return LaidOut(placed, heights.toList(), rows.dividers, compactGroups)
    }

    private inner class LaidOut(
        val placed: List<Pair<Node, UnitPlace>>,
        val heights: List<Double>,
        val dividers: List<DividerPlace>,
        val compacted: Set<ToolbarGroup>,
    ) {
        fun gaps() = if (heights.isEmpty()) 0.0 else snapSpaceY(vgap) * (heights.size - 1)
    }

    /** A [run] of nodes as an entry of the compaction: a group with both forms, any other run with its one unit. */
    private fun entry(run: List<Node>): ToolbarEntry {
        val group = run.singleOrNull() as? ToolbarGroup ?: return ToolbarEntry(unit(run))
        val margin = getMargin(group) ?: Insets.EMPTY

        fun form(compacted: Boolean) =
            groupWidth(group, compacted)?.let { width ->
                ToolbarUnit(width, width, snapSpaceX(margin.left), snapSpaceX(margin.right), group = true)
            }

        val compactable = group.hasCompactForm
        return ToolbarEntry(form(false), if (compactable) form(true) else null, group.compactRank, compactable)
    }

    /** The width of [group] in one form, `null` when that form has no managed node and takes no room. */
    private fun groupWidth(
        group: ToolbarGroup,
        compacted: Boolean,
    ): Double? = if (group.formEmpty(compacted)) null else snapSizeX(group.formWidth(compacted))

    private fun unit(run: List<Node>): ToolbarUnit {
        val width = offsets(run).last() + snapSizeX(run.last().prefWidth(-1.0))
        val first = getMargin(run.first()) ?: Insets.EMPTY
        val last = getMargin(run.last()) ?: Insets.EMPTY
        return ToolbarUnit(
            prefWidth = width,
            // A single node may shrink to its minimum. The nodes of a run are placed at their preferred widths
            // (rowsFor), so the run's width is what they take.
            minWidth = if (run.size == 1) snapSizeX(run.first().minWidth(-1.0)) else width,
            leftMargin = snapSpaceX(first.left),
            rightMargin = snapSpaceX(last.right),
            separator = run.first() is Separator,
        )
    }

    /** The x of each node of a [group] (one node: 0) from the first node's left edge. */
    private fun offsets(group: List<Node>): List<Double> {
        var end = 0.0
        return group.mapIndexed { index, node ->
            val margin = getMargin(node) ?: Insets.EMPTY
            val x = if (index == 0) 0.0 else end + snapSpaceX(hgap) + snapSpaceX(margin.left)
            end = x + snapSizeX(node.prefWidth(-1.0)) + snapSpaceX(margin.right)
            x
        }
    }

    /** The managed [nodes] as units: runs of toggle buttons of one group together, every other node alone. */
    private fun runsOf(nodes: List<Node>): List<List<Node>> =
        runs(nodes.filter { it.isManaged }) { (it as? ToggleButton)?.toggleGroup }

    /**
     * The least distance between the leading and the trailing side: twice [hgap], at least 12 px, and at least the
     * [groupGap] in a toolbar with groups, so that the sides are not closer than two groups of one side.
     */
    private fun sideGap(): Double {
        val base = maxOf(2 * snapSpaceX(hgap), MIN_GROUP_DISTANCE)
        val grouped = (leading + trailing).any { it is ToolbarGroup && it.isManaged }
        return if (grouped) maxOf(base, snapSpaceX(groupGap)) else base
    }

    companion object {
        /** The least distance between the leading and the trailing nodes on the first row. */
        private const val MIN_GROUP_DISTANCE = 12.0

        private const val DEFAULT_VGAP = 2.0
        private const val DEFAULT_GROUP_GAP = 16.0
        private const val STYLE_CLASS = "wrapping-toolbar"
        private const val DIVIDER_STYLE_CLASS = "toolbar-divider"

        /** A divider's height as a share of its row's. */
        private const val DIVIDER_HEIGHT = 0.6
        private const val DIVIDER_WIDTH = 1.0
        private const val MARGIN = "wrapping-toolbar-margin"
        private val ROW_EDGE: PseudoClass = PseudoClass.getPseudoClass("row-edge")

        private val USER_AGENT_STYLESHEET =
            checkNotNull(
                WrappingToolbar::class.java.getResource("/dev/sluide/editors/core/wrapping-toolbar.css"),
            ).toExternalForm()

        private val HGAP: CssMetaData<WrappingToolbar, Number> = gapMetaData("-fx-hgap", 0.0) { it.hgapProperty() }
        private val VGAP: CssMetaData<WrappingToolbar, Number> =
            gapMetaData("-fx-vgap", DEFAULT_VGAP) { it.vgapProperty() }
        private val GROUP_GAP: CssMetaData<WrappingToolbar, Number> =
            gapMetaData("-fx-group-gap", DEFAULT_GROUP_GAP) { it.groupGapProperty() }

        private val CSS_META_DATA: List<CssMetaData<out Styleable, *>> =
            Region.getClassCssMetaData() + listOf(HGAP, VGAP, GROUP_GAP)

        /** Sets [node]'s margin in its toolbar, as `HBox.setMargin` does; `null` removes it. */
        @JvmStatic
        fun setMargin(
            node: Node,
            insets: Insets?,
        ) {
            if (insets == null) node.properties.remove(MARGIN) else node.properties[MARGIN] = insets
            (node.parent as? WrappingToolbar)?.requestLayout()
        }

        /** [node]'s margin in its toolbar, `null` if none was set. */
        @JvmStatic
        fun getMargin(node: Node): Insets? = node.properties[MARGIN] as? Insets

        /**
         * The CSS properties of the toolbar: those of a [Region], `-fx-hgap`, `-fx-vgap` and `-fx-group-gap`. Not
         * `@JvmStatic`: it would clash with `Region.getClassCssMetaData()` on the JVM.
         */
        fun getClassCssMetaData(): List<CssMetaData<out Styleable, *>> = CSS_META_DATA

        private fun gapMetaData(
            property: String,
            default: Double,
            styleable: (WrappingToolbar) -> StyleableDoubleProperty,
        ): CssMetaData<WrappingToolbar, Number> =
            object : CssMetaData<WrappingToolbar, Number>(property, StyleConverter.getSizeConverter(), default) {
                override fun isSettable(toolbar: WrappingToolbar) = !styleable(toolbar).isBound

                override fun getStyleableProperty(toolbar: WrappingToolbar): StyleableProperty<Number> =
                    styleable(toolbar)
            }
    }
}
