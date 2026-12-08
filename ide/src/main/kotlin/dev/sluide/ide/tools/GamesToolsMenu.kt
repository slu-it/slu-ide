package dev.sluide.ide.tools

import dev.sluide.editors.area.EditorTab
import dev.sluide.games.Game

/**
 * The Games menu logic over the window's [games] (ADR 0208): one tool per game, sorted by title ignoring case, with
 * the game's title, tab and logo. Sets every game's `showTab` to open its own tool. Used on the JavaFX thread.
 */
internal fun gamesToolsMenu(
    games: List<Game>,
    tabs: () -> List<EditorTab>,
    openTab: (EditorTab) -> Unit,
    select: (EditorTab) -> Unit,
): ToolsMenu {
    val entries =
        games
            .map { it to WindowTool(it.title, it::createTab, graphic = it::logo) }
            .sortedBy { (_, tool) -> tool.title.lowercase() }
    val menu = ToolsMenu(tabs, openTab, select, entries.map { (_, tool) -> tool }, "Games")
    entries.forEach { (game, tool) -> game.showTab = { menu.open(tool) } }
    return menu
}
