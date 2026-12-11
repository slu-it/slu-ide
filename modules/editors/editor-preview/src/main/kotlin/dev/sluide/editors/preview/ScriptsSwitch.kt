package dev.sluide.editors.preview

import javafx.application.Platform
import javafx.beans.property.BooleanProperty
import javafx.beans.property.SimpleBooleanProperty

/**
 * The switch that lets the page's own scripts run, if the preview [offers that][Preview.offersScripts]: turning it on
 * asks [confirm] first and renders again through [rerender]. [setEnabled] is the engine's script flag, off from the
 * start for a preview that offers scripts; [runLater] defers taking back a refused switch.
 */
internal class ScriptsSwitch(
    offersScripts: Boolean,
    private val setEnabled: (Boolean) -> Unit,
    private val confirm: () -> Boolean,
    private val rerender: () -> Unit,
    private val runLater: (Runnable) -> Unit = Platform::runLater,
) {
    val allowed: BooleanProperty = SimpleBooleanProperty(false)

    /** What the engine's flag was last set to. */
    private var enabled = !offersScripts

    init {
        setEnabled(enabled)
        allowed.addListener { _, _, on ->
            // Also the toggle going back off after the warning was cancelled: nothing changed, nothing to render.
            if (!offersScripts || enabled == on) return@addListener
            if (on && !confirm()) {
                runLater { allowed.set(false) }
                return@addListener
            }
            enabled = on
            setEnabled(on)
            rerender()
        }
    }
}
