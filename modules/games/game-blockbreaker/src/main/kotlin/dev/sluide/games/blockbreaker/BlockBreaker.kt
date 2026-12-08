package dev.sluide.games.blockbreaker

import dev.sluide.editors.area.EditorTab
import dev.sluide.games.Game
import dev.sluide.games.blockbreaker.ui.BlockBreakerTab
import dev.sluide.games.blockbreaker.ui.BlockBreakerView
import dev.sluide.games.blockbreaker.ui.blockBreakerLogo
import dev.sluide.games.common.GameZoomPreferences
import javafx.scene.Node
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The Block Breaker game of one window: creates its tab and keeps the game, so that it outlives the tab. The `ide`
 * module sets [showTab].
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class BlockBreaker internal constructor(
    preferences: BlockBreakerPreferences,
    private val tabFactory: (BlockBreakerModel) -> EditorTab,
) : Game {
    override val title = "Block Breaker"

    @Autowired
    constructor(
        preferences: BlockBreakerPreferences,
        zoomPreferences: GameZoomPreferences,
    ) : this(preferences, { BlockBreakerTab(BlockBreakerView(it, zoomPreferences)) })

    /** Shows the Block Breaker tab of the window (opening it if needed); set by ide. */
    override var showTab: () -> Unit = {}

    /** The game of the window; outlives the tab. */
    internal val model = BlockBreakerModel(preferences)

    /** A new Block Breaker tab on the window's game, which outlives the tab. */
    override fun createTab(): EditorTab = tabFactory(model)

    /** A new logo node for the Games menu item and the tab header: a 16 by 16 vector drawing. */
    override fun logo(): Node = blockBreakerLogo()
}
