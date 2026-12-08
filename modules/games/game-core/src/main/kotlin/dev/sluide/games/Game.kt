package dev.sluide.games

import dev.sluide.editors.area.EditorTab
import javafx.scene.Node

/**
 * A game of the Games menu (ADR 0208): a window-scoped Spring bean per game. The `ide` module injects every `Game`
 * bean of a window and builds the Games menu from them, so a new game needs no other code in `ide`.
 */
interface Game {
    /** The Games menu item and the tab title. */
    val title: String

    /** A new tab on the window's game, which outlives the tab. */
    fun createTab(): EditorTab

    /** A new 16 by 16 logo for the menu item and the tab header. */
    fun logo(): Node

    /** Shows the game's tab of the window (opening it if needed); set by `ide`. */
    var showTab: () -> Unit
}
