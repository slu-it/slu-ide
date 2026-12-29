package dev.sluide.editors.area

import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem

/** The context menu of the header of [tab] on [side]: the close actions, the move to the other side and file items. */
internal fun tabContextMenu(
    tab: EditorTab,
    side: Side,
    editorTabs: EditorTabs,
    menuHooks: TabMenuHooks,
    /** Runs the action, which closes the tabs, unless closing them is not confirmed. */
    close: (tabs: List<EditorTab>, action: () -> Unit) -> Unit,
    moveTo: (EditorTab, Side, Int) -> Unit,
): ContextMenu {
    fun item(
        text: String,
        action: () -> Unit,
    ) = MenuItem(text).apply { setOnAction { action() } }

    // The confirmation can take long enough for the tab to close itself (EditorTab.closeRequested) meanwhile.
    fun ifOpen(action: () -> Unit) {
        if (tab in editorTabs.tabs) action()
    }
    val closeOthers =
        item("Close Others") { close(editorTabs.othersOf(tab)) { ifOpen { editorTabs.closeOthers(tab) } } }
    val closeLeft =
        item(
            "Close Tabs to the Left",
        ) { close(editorTabs.leftOf(tab)) { ifOpen { editorTabs.closeLeftOf(tab) } } }
    val closeRight =
        item(
            "Close Tabs to the Right",
        ) { close(editorTabs.rightOf(tab)) { ifOpen { editorTabs.closeRightOf(tab) } } }
    val moveRight =
        item("Move to Right Side") { moveTo(tab, Side.RIGHT, editorTabs.tabsOf(Side.RIGHT).size) }
    val moveLeft =
        item("Move to Left Side") { moveTo(tab, Side.LEFT, editorTabs.tabsOf(Side.LEFT).size) }
    val file = tab as? OpenFile
    val history = item("Show History") { file?.let { menuHooks.showHistory?.invoke(it.path) } }
    val select = item("Select in Explorer") { file?.let { menuHooks.selectInExplorer?.invoke(it.path) } }
    val fileItems = listOf(SeparatorMenuItem(), history, select)
    // The view's own items with their separator, read again on each showing.
    var viewItems = emptyList<MenuItem>()
    return ContextMenu(
        item("Close") { close(listOf(tab)) { editorTabs.close(tab) } },
        SeparatorMenuItem(),
        closeOthers,
        closeLeft,
        closeRight,
        SeparatorMenuItem(),
        item("Close All") { close(editorTabs.tabsOf(side).toList()) { editorTabs.closeAll(side) } },
    ).apply {
        styleClass += "tab-context-menu"
        setOnShowing {
            items.removeAll(listOf(moveRight, moveLeft))
            items.add(1, if (side == Side.LEFT) moveRight else moveLeft)
            moveRight.isDisable = !editorTabs.split.get() && editorTabs.tabsOf(Side.LEFT).size <= 1
            val sideTabs = editorTabs.tabsOf(side)
            val index = sideTabs.indexOf(tab)
            closeOthers.isDisable = sideTabs.size <= 1
            closeLeft.isDisable = index <= 0
            closeRight.isDisable = index >= sideTabs.lastIndex
            // Only for files, and only while the window offers it.
            items.removeAll(fileItems)
            items.removeAll(viewItems)
            viewItems = emptyList()
            if (file != null) {
                val offered =
                    listOfNotNull(
                        history.takeIf { menuHooks.showHistory != null },
                        select.takeIf { menuHooks.selectInExplorer != null },
                    )
                if (offered.isNotEmpty()) items.addAll(listOf(fileItems.first()) + offered)
                history.isDisable = !menuHooks.canShowHistory(file.path)
                select.isDisable = !menuHooks.canSelectInExplorer(file.path)
                val own = file.editor.tabMenuItems
                if (own.isNotEmpty()) {
                    viewItems = listOf(SeparatorMenuItem()) + own
                    items.addAll(viewItems)
                }
            }
        }
    }
}
