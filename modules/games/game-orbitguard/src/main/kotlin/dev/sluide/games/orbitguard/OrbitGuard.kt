package dev.sluide.games.orbitguard

import dev.sluide.editors.area.EditorTab
import dev.sluide.games.Game
import dev.sluide.games.common.GameZoomPreferences
import dev.sluide.games.orbitguard.ui.OrbitGuardTab
import dev.sluide.games.orbitguard.ui.OrbitGuardView
import dev.sluide.games.orbitguard.ui.orbitGuardLogo
import javafx.scene.Node
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component

/**
 * The Orbit Guard game of one window: creates its tab and keeps the game, so that it outlives the tab. The `ide`
 * module sets [showTab].
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class OrbitGuard internal constructor(
    preferences: OrbitGuardPreferences,
    private val tabFactory: (OrbitGuardModel) -> EditorTab,
) : Game {
    override val title = "Orbit Guard"

    @Autowired
    constructor(
        preferences: OrbitGuardPreferences,
        zoomPreferences: GameZoomPreferences,
    ) : this(preferences, { OrbitGuardTab(OrbitGuardView(it, zoomPreferences)) })

    /** Shows the Orbit Guard tab of the window (opening it if needed); set by ide. */
    override var showTab: () -> Unit = {}

    /** The game of the window; outlives the tab. */
    internal val model = OrbitGuardModel(preferences)

    /** A new Orbit Guard tab on the window's game, which outlives the tab. */
    override fun createTab(): EditorTab = tabFactory(model)

    /** A new logo node for the Games menu item and the tab header: a 16 by 16 vector drawing. */
    override fun logo(): Node = orbitGuardLogo()
}
