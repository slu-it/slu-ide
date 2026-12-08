package dev.sluide.games.minesweeper

import dev.sluide.editors.area.EditorTab
import dev.sluide.games.Game
import dev.sluide.games.common.GameZoomPreferences
import dev.sluide.games.minesweeper.ui.MinesweeperTab
import dev.sluide.games.minesweeper.ui.MinesweeperView
import dev.sluide.games.minesweeper.ui.minesweeperLogo
import javafx.scene.Node
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The Minesweeper game of one window: creates its tab and keeps the game, so that it outlives the tab (ADR 0110).
 * The `ide` module sets [showTab].
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class Minesweeper internal constructor(
    preferences: MinesweeperPreferences,
    private val tabFactory: (MinesweeperModel) -> EditorTab,
) : Game {
    override val title = "Minesweeper"

    @Autowired
    constructor(
        preferences: MinesweeperPreferences,
        zoomPreferences: GameZoomPreferences,
    ) : this(preferences, { MinesweeperTab(MinesweeperView(it, zoomPreferences)) })

    /** Shows the Minesweeper tab of the window (opening it if needed); set by ide. */
    override var showTab: () -> Unit = {}

    /** The game of the window; outlives the tab. */
    internal val model = MinesweeperModel(preferences)

    /** A new Minesweeper tab on the window's game, which outlives the tab. */
    override fun createTab(): EditorTab = tabFactory(model)

    /** A new logo node for the Games menu item and the tab header: a 16 by 16 vector drawing. */
    override fun logo(): Node = minesweeperLogo()
}
