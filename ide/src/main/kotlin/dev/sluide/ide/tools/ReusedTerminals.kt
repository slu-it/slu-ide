package dev.sluide.ide.tools

import dev.sluide.editors.area.EditorTab
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.stage.Window

/**
 * Runs a command in a terminal tab named [name], reusing the tab of this class's earlier run of that name (ADR 0217's
 * "Run <bin>"): one that has ended is replaced by the new run, one that still runs asks first and is stopped on yes,
 * and without such a tab a new one opens. Only tabs this class opened count, and only while they are open. The new tab
 * goes to the end of the side the old one was on, selected there. The window's tabs and terminals come in as
 * functions, so this has no JavaFX of its own; FX thread.
 */
internal class ReusedTerminals(
    private val isOpen: (EditorTab) -> Boolean,
    private val hasEnded: (EditorTab) -> Boolean,
    private val isOnRight: (EditorTab) -> Boolean?,
    private val close: (EditorTab) -> Unit,
    private val open: (EditorTab) -> Unit,
    private val openOnSide: (EditorTab, right: Boolean) -> Unit,
) {
    private val opened = mutableMapOf<String, EditorTab>()

    /** The names whose tab is held for reuse; tests read it. */
    internal val held: Set<String> get() = opened.keys

    /**
     * Runs [name] with [start], which opens the terminal and returns its tab (it may throw). A tab that still runs is
     * replaced only if [stopRunning] says yes, and closed before [start], as the new run may need what the old one
     * holds (a port, cargo's lock): a failed start then leaves no tab. An ended tab stays until [start] has succeeded.
     */
    fun run(
        name: String,
        stopRunning: () -> Boolean,
        start: () -> EditorTab,
    ) {
        // A closed tab is let go, so that its scrollback is not held until its name runs again.
        opened.values.removeAll { !isOpen(it) }
        val existing = opened[name]
        if (existing == null) {
            show(name, start(), null)
            return
        }
        val right = isOnRight(existing)
        if (hasEnded(existing)) {
            val tab = start()
            close(existing)
            show(name, tab, right)
            return
        }
        if (!stopRunning()) return
        close(existing)
        // Let go of it before the start, which may fail.
        opened.remove(name)
        show(name, start(), right)
    }

    private fun show(
        name: String,
        tab: EditorTab,
        right: Boolean?,
    ) {
        opened[name] = tab
        if (right == null) open(tab) else openOnSide(tab, right)
    }
}

internal val STOP_AND_RUN = ButtonType("Stop and Run", ButtonBar.ButtonData.OK_DONE)

/** The question of [askToStop]: Cancel is the default button and has the focus, as the run would end the command. */
internal fun stopAndRunAlert(
    name: String,
    owner: Window?,
): Alert =
    Alert(
        Alert.AlertType.CONFIRMATION,
        "$name is still running. Stop it and run again?",
        STOP_AND_RUN,
        ButtonType.CANCEL,
    ).apply {
        owner?.let(::initOwner)
        title = "Run"
        headerText = null
        val cancel = dialogPane.lookupButton(ButtonType.CANCEL) as Button
        (dialogPane.lookupButton(STOP_AND_RUN) as Button).isDefaultButton = false
        cancel.isDefaultButton = true
    }

/** Asks whether to stop the running [name] for a new run; a dismissed dialog says no. */
internal fun askToStop(
    owner: Window?,
    name: String,
): Boolean = stopAnswer(stopAndRunAlert(name, owner).showAndWait().orElse(null))

/** Whether the [result] of a [stopAndRunAlert] stops the run; Cancel and a dismissed dialog (`null`) do not. */
internal fun stopAnswer(result: ButtonType?): Boolean = result == STOP_AND_RUN
