package dev.sluide.editors.area

import dev.sluide.editors.core.FileView

/**
 * The views the area shows now: of the selected tab of each side (ADR 0134), the left one first, only for file tabs;
 * a file shows its diff instead of its editor while the diff is over it. Others (terminals, tools) are no [FileView]s.
 */
fun EditorArea.shownViews(): List<FileView> = editorTabs.shownViews()

internal fun EditorTabs.shownViews(): List<FileView> =
    Side.entries.mapNotNull { (selectedOf(it).get() as? OpenFile)?.view }
