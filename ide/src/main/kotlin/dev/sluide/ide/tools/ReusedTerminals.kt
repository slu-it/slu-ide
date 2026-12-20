package dev.sluide.ide.tools

import dev.sluide.editors.area.EditorTab
import javafx.application.Platform
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.stage.Window

/**
 * Runs a command in a terminal tab named [name], reusing the tab of an earlier run (ADR 0217's "Run <bin>"): one that
 * has ended is replaced by the new run, one that still runs asks first ([confirmStop]) and is stopped on yes, and
 * without such a tab a new one opens. The new tab goes to the end of the side the old one was on, selected there. The
 * window's tabs and terminals come in as functions, so this has no JavaFX of its own; FX thread.
 */
internal class ReusedTerminals(
    private val tabs: () -> List<EditorTab>,
    private val isTerminal: (EditorTab) -> Boolean,
    private val hasEnded: (EditorTab) -> Boolean,
    private val isOnRight: (EditorTab) -> Boolean?,
    private val close: (EditorTab) -> Unit,
    private val open: (EditorTab) -> Unit,
    private val openOnSide: (EditorTab, right: Boolean) -> Unit,
    private val confirmStop: (name: String) -> Boolean,
) {
    /**
     * Runs [name] with [start], which opens the terminal and returns its tab (it may throw; the old tab is gone by
     * then, as the user chose to replace it).
     */
    fun run(
        name: String,
        start: () -> EditorTab,
    ) {
        val existing = tabs().firstOrNull { isTerminal(it) && isTitled(it.title.value, name) }
        if (existing == null) {
            open(start())
            return
        }
        if (!hasEnded(existing) && !confirmStop(name)) return
        val right = isOnRight(existing)
        close(existing)
        val tab = start()
        if (right == null) open(tab) else openOnSide(tab, right)
    }
}

/** Whether a terminal tab's [title] is [name]'s: the name itself, or with "(exited)" or "(exited N)" after it. */
internal fun isTitled(
    title: String,
    name: String,
): Boolean = title == name || title == "$name (exited)" || (title.startsWith("$name (exited ") && title.endsWith(")"))

private val STOP_BUTTON = ButtonType("Stop and Run", ButtonBar.ButtonData.OK_DONE)

/** The question of [askToStop]: Cancel is the default button and has the focus, as the run would end the command. */
internal fun stopAndRunAlert(
    name: String,
    owner: Window?,
): Alert =
    Alert(
        Alert.AlertType.CONFIRMATION,
        "$name is still running. Stop it and run again?",
        STOP_BUTTON,
        ButtonType.CANCEL,
    ).apply {
        owner?.let(::initOwner)
        title = "Run"
        headerText = null
        val cancel = dialogPane.lookupButton(ButtonType.CANCEL) as Button
        (dialogPane.lookupButton(STOP_BUTTON) as Button).isDefaultButton = false
        cancel.isDefaultButton = true
        // Later, since the dialog focuses a button of its own once shown.
        setOnShown { Platform.runLater(cancel::requestFocus) }
    }

/** Asks whether to stop the running [name] for a new run; a dismissed dialog says no. */
internal fun askToStop(
    owner: Window?,
    name: String,
): Boolean = stopAndRunAlert(name, owner).showAndWait().orElse(null) == STOP_BUTTON
