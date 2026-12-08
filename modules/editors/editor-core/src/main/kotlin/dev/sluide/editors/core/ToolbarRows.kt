package dev.sluide.editors.core

/**
 * What the row layout of a [WrappingToolbar] knows of one of its nodes: its preferred and minimum width, its left and
 * right margin, whether it is a [separator], which is not shown at a row's start or end, and whether it is a feature
 * [group] ([ToolbarGroup], ADR 0207), which is set apart from its neighbours on a row by the group gap and a divider.
 */
internal data class ToolbarUnit(
    val prefWidth: Double,
    val minWidth: Double = prefWidth,
    val leftMargin: Double = 0.0,
    val rightMargin: Double = 0.0,
    val separator: Boolean = false,
    val group: Boolean = false,
)

/**
 * Where a unit goes: its [row], the [x] of the node itself (after its left margin) from the left edge of the content
 * and its [width]. A separator at a row's start or end is not [shown] and has no width.
 */
internal data class UnitPlace(
    val row: Int,
    val x: Double,
    val width: Double,
    val shown: Boolean = true,
)

/** A divider between two units of a [row]: the [x] of the middle of the gap between them. */
internal data class DividerPlace(
    val row: Int,
    val x: Double,
)

/**
 * The places of the [leading] and [trailing] units, in their order, the number of rows with a shown unit and the
 * [dividers] between neighbouring units of a row of which at least one is a group.
 */
internal data class ToolbarRows(
    val leading: List<UnitPlace>,
    val trailing: List<UnitPlace>,
    val count: Int,
    val dividers: List<DividerPlace> = emptyList(),
)

/**
 * Lays out a toolbar's units in rows [available] wide (ADR 0135). The [trailing] units stay at the right end of the
 * first row; the [leading] units fill the first row from the left up to [sideGap] before them and continue on further
 * rows at full width. Only when the trailing units alone are wider than [available] do they wrap themselves, each of
 * their rows right-aligned; the leading units then fill the free space left of the last of those rows, up to
 * [sideGap] before its first unit, and continue on the rows below. Units on a row are [hgap] apart, or [groupGap] when
 * one of the two is a group (plus their margins, as in an `HBox`); a unit starting a row drops its left margin. A unit
 * alone on a row and wider than it gets the row's width, but not less than its minimum width. Between two shown units
 * of one side on one row of which one is a group there is a divider (ADR 0207); none at a row's start or end and none
 * between the two sides.
 */
internal fun toolbarRows(
    available: Double,
    leading: List<ToolbarUnit>,
    trailing: List<ToolbarUnit>,
    hgap: Double,
    sideGap: Double,
    groupGap: Double = hgap,
): ToolbarRows {
    val right = flow(trailing, available, available, firstMayStayEmpty = false, hgap, groupGap)
    val trailingPlaces =
        right.places.map { place ->
            // Right-aligned; a unit wider than the row overflows on the right, where the toolbar clips it.
            place.copy(x = place.x + maxOf(0.0, available - right.rowEnds[place.row]))
        }
    val left =
        if (right.count == 0) {
            flow(leading, available, available, firstMayStayEmpty = false, hgap, groupGap)
        } else {
            val beside = available - right.rowEnds[right.count - 1] - sideGap
            flow(leading, beside, available, firstMayStayEmpty = true, hgap, groupGap).shifted(right.count - 1)
        }
    return ToolbarRows(
        left.places,
        trailingPlaces,
        maxOf(left.count, right.count),
        dividers(leading, left.places) + dividers(trailing, trailingPlaces),
    )
}

/** The dividers between neighbouring shown [units] of one side on one row of which one is a group. */
private fun dividers(
    units: List<ToolbarUnit>,
    places: List<UnitPlace>,
): List<DividerPlace> {
    val result = mutableListOf<DividerPlace>()
    var previous: Int? = null
    for ((index, place) in places.withIndex()) {
        if (!place.shown) continue
        val before = previous?.takeIf { places[it].row == place.row }
        if (before != null && (units[before].group || units[index].group)) {
            val end = places[before].x + places[before].width
            result += DividerPlace(place.row, (end + place.x) / 2)
        }
        previous = index
    }
    return result
}

/** The width that shows [leading], [sideGap] and [trailing] on one row, gaps as in [toolbarRows]. */
internal fun toolbarPrefWidth(
    leading: List<ToolbarUnit>,
    trailing: List<ToolbarUnit>,
    hgap: Double,
    sideGap: Double,
    groupGap: Double = hgap,
): Double {
    val unbounded = Double.POSITIVE_INFINITY
    val left = flow(leading, unbounded, unbounded, firstMayStayEmpty = false, hgap, groupGap)
    val right = flow(trailing, unbounded, unbounded, firstMayStayEmpty = false, hgap, groupGap)
    val gap = if (left.count > 0 && right.count > 0) sideGap else 0.0
    return (left.rowEnds.firstOrNull() ?: 0.0) + gap + (right.rowEnds.firstOrNull() ?: 0.0)
}

/**
 * Places per unit (rows counted from this group's first row), the used width per row and the rows with a shown unit.
 */
private class Flow(
    val places: List<UnitPlace>,
    val rowEnds: List<Double>,
    val count: Int,
) {
    fun shifted(rows: Int) =
        Flow(
            places.map { it.copy(row = it.row + rows) },
            List(rows) { 0.0 } + rowEnds,
            if (count == 0) 0 else count + rows,
        )
}

private const val EPSILON = 1e-6

/**
 * Packs [units] left to right into rows: the first [firstWidth] wide, the others [width]. With [firstMayStayEmpty], a
 * unit that does not fit the first row even alone goes to the second; otherwise a unit alone on a row is shrunk to it.
 * Neighbours are [hgap] apart, [groupGap] when one of them is a group.
 */
private fun flow(
    units: List<ToolbarUnit>,
    firstWidth: Double,
    width: Double,
    firstMayStayEmpty: Boolean,
    hgap: Double,
    groupGap: Double,
): Flow {
    val places = mutableListOf<UnitPlace>()
    val rowEnds = mutableListOf<Double>()
    // The shown units of the current row, by index.
    val members = mutableListOf<Int>()
    var row = 0
    var end = 0.0

    fun rowWidth() = if (row == 0) firstWidth else width

    fun closeRow() {
        while (members.isNotEmpty() && units[members.last()].separator) {
            val last = members.removeAt(members.lastIndex)
            places[last] = places[last].copy(width = 0.0, shown = false)
        }
        rowEnds += members.lastOrNull()?.let { places[it].x + places[it].width + units[it].rightMargin } ?: 0.0
        members.clear()
        end = 0.0
        row++
    }

    units.forEachIndexed { index, unit ->
        if (members.isNotEmpty()) {
            val gap = if (unit.group || units[members.last()].group) groupGap else hgap
            val x = end + gap + unit.leftMargin
            if (x + unit.prefWidth + unit.rightMargin <= rowWidth() + EPSILON) {
                places += UnitPlace(row, x, unit.prefWidth)
                members += index
                end = x + unit.prefWidth + unit.rightMargin
                return@forEachIndexed
            }
            closeRow()
        }
        if (unit.separator) {
            places += UnitPlace(row, 0.0, 0.0, shown = false)
            return@forEachIndexed
        }
        if (row == 0 && firstMayStayEmpty && unit.prefWidth + unit.rightMargin > firstWidth + EPSILON) closeRow()
        val fitted = maxOf(minOf(unit.prefWidth, rowWidth() - unit.rightMargin), unit.minWidth)
        places += UnitPlace(row, 0.0, fitted)
        members += index
        end = fitted + unit.rightMargin
    }
    // A separator hidden at the start of a last row still gets that row's end.
    if (members.isNotEmpty() || places.any { it.row == row }) closeRow()
    val count = places.filter { it.shown }.maxOfOrNull { it.row + 1 } ?: 0
    return Flow(places, rowEnds, count)
}

/**
 * Splits [items] into runs of consecutive items with the same (identical) non-null [key]; an item with a null key is
 * a run of its own. The toolbar merges the toggle buttons of one toggle group this way.
 */
internal fun <T> runs(
    items: List<T>,
    key: (T) -> Any?,
): List<List<T>> {
    val result = mutableListOf<MutableList<T>>()
    var previous: Any? = null
    for (item in items) {
        val current = key(item)
        if (current != null && current === previous) result.last() += item else result += mutableListOf(item)
        previous = current
    }
    return result
}

/**
 * What the compaction of a [WrappingToolbar] knows of one of its units (ADR 0207): the unit in its [full] form and in
 * its [compact] form, `null` for a form that takes no room (it has no managed node), whether it has a compact form at
 * all ([compactable]) and its [rank]: the lower, the earlier it is compacted. A plain node is an entry without a
 * compact form. Compared by identity.
 */
internal class ToolbarEntry(
    val full: ToolbarUnit?,
    val compact: ToolbarUnit? = null,
    val rank: Int = Int.MAX_VALUE,
    compactable: Boolean = compact != null,
) {
    /**
     * Whether the compaction may choose the compact form: it has one and its full form takes room. A group whose full
     * form has no managed node is a hidden feature (the zoom in Source) and stays without room in either form.
     */
    val compactable: Boolean = compactable && full != null

    /** The unit in the form [compacted] chooses, `null` when that form takes no room. */
    fun form(compacted: Set<ToolbarEntry>): ToolbarUnit? = if (this in compacted) compact else full

    /** The least width the entry takes in any form it may show (the toolbar's minimum width is the widest of these). */
    val narrowestWidth: Double
        get() =
            when {
                full == null -> 0.0
                compactable -> minOf(full.minWidth, compact?.minWidth ?: 0.0)
                else -> full.minWidth
            }
}

/**
 * The entries of [leading] and [trailing] to show compact in a toolbar row [available] wide (ADR 0207): none when
 * everything fits on one row in its full form; otherwise the compactable ones in ascending [ToolbarEntry.rank], the
 * entries of one rank together, until the whole toolbar fits on one row ([toolbarPrefWidth] with the same gaps); when it
 * never fits, all compactable entries, and the rows wrap. Depends only on the widths, so a layout cannot oscillate.
 */
internal fun toolbarCompaction(
    available: Double,
    leading: List<ToolbarEntry>,
    trailing: List<ToolbarEntry>,
    hgap: Double,
    sideGap: Double,
    groupGap: Double,
): Set<ToolbarEntry> {
    val compactable = (leading + trailing).filter { it.compactable }
    var compacted = emptySet<ToolbarEntry>()
    // First all full (no entry has the rank null), then one rank more at a time.
    for (rank in listOf<Int?>(null) + compactable.map { it.rank }.distinct().sorted()) {
        compacted = compacted + compactable.filter { it.rank == rank }
        val width =
            toolbarPrefWidth(
                leading.mapNotNull { it.form(compacted) },
                trailing.mapNotNull { it.form(compacted) },
                hgap,
                sideGap,
                groupGap,
            )
        if (width <= available + EPSILON) break
    }
    return compacted
}
