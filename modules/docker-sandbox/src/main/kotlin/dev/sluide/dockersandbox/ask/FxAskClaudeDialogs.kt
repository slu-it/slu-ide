package dev.sluide.dockersandbox.ask

import dev.sluide.dockersandbox.SessionChoice
import dev.sluide.dockersandbox.SessionPicker
import javafx.application.Platform
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.scene.control.Dialog
import javafx.scene.control.ListCell
import javafx.scene.control.ListView
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.layout.Region
import javafx.stage.Window

/** The [SessionPicker] as a JavaFX dialog over the window of the editor ([owner]). */
internal class FxAskClaudeDialogs(
    private val owner: () -> Window?,
) : SessionPicker {
    override fun chooseSession(
        sessions: List<String>,
        newSession: String,
        newSessionProblem: String?,
        preselected: Int,
    ): SessionChoice? =
        SessionChooser(sessions, newSession, newSessionProblem, preselected, owner()).dialog.showAndWait().orElse(null)
}

/**
 * The chooser dialog, built apart from showing it so that a test can show it without `showAndWait` blocking: a list of
 * the [sessions] and the new session's row, the [preselected] row selected and focused once shown. "Ask" (default)
 * answers the selected row; a new session that has a [newSessionProblem] is shown with it and cannot be chosen.
 */
internal class SessionChooser(
    sessions: List<String>,
    newSession: String,
    newSessionProblem: String?,
    preselected: Int,
    owner: Window?,
) {
    private val newSessionIndex = sessions.size
    private val askType = ButtonType("Ask", ButtonBar.ButtonData.OK_DONE)

    val list =
        ListView<String>().apply {
            items.setAll(sessions + (if (newSessionProblem == null) newSession else "$newSession — $newSessionProblem"))
            selectionModel.select(preselected.coerceIn(0, newSessionIndex))
            // A first guess of three rows, to keep the first frame from ListView's default 400 px; sizeToRows corrects
            // it from the real cell height once shown.
            prefHeight = 3 * 24 + 4.0
            prefWidth = 420.0
            minHeight = Region.USE_PREF_SIZE
            setCellFactory {
                object : ListCell<String>() {
                    init {
                        // A double-click on a row of its own (not on the empty part of the list) is Ask.
                        setOnMouseClicked {
                            if (!isEmpty && it.button == MouseButton.PRIMARY &&
                                it.clickCount == 2
                            ) {
                                ask.fire()
                            }
                        }
                    }

                    override fun updateItem(
                        item: String?,
                        empty: Boolean,
                    ) {
                        super.updateItem(item, empty)
                        text = item
                        isDisable = index == newSessionIndex && newSessionProblem != null
                    }
                }
            }
        }

    val dialog: Dialog<SessionChoice> =
        Dialog<SessionChoice>().apply {
            initOwner(owner)
            title = "Ask Claude"
            headerText = "Which session should explain this?"
            dialogPane.content = list
            dialogPane.minHeight = Region.USE_PREF_SIZE
            dialogPane.buttonTypes.setAll(askType, ButtonType.CANCEL)
            setResultConverter { type -> if (type == askType) choice() else null }
            setOnShown {
                Platform.runLater {
                    sizeToRows()
                    list.requestFocus()
                }
            }
        }

    private val ask = dialog.dialogPane.lookupButton(askType) as Button

    init {
        ask.disableProperty().bind(
            list.selectionModel.selectedIndexProperty().map {
                it.toInt() < 0 || (it.toInt() == newSessionIndex && newSessionProblem != null)
            },
        )
        // ListView's behavior consumes Escape (it ends an edit), so the dialog would not see it: Escape cancels here.
        list.addEventFilter(KeyEvent.KEY_PRESSED) {
            if (it.code == KeyCode.ESCAPE) {
                (dialog.dialogPane.lookupButton(ButtonType.CANCEL) as Button).fire()
            }
        }
        // Enter on a choosable row is Ask (a disabled button does not fire); ListView's own behavior consumes the key.
        list.setOnKeyPressed {
            if (it.code == KeyCode.ENTER) {
                ask.fire()
            }
        }
    }

    /**
     * Sizes the list to its rows, at least three and at most ten, from the height of a real cell (the font decides it;
     * known only once the list is shown), and the dialog's window to the list.
     */
    private fun sizeToRows() {
        val cell = list.lookupAll(".list-cell").filterIsInstance<ListCell<*>>().firstOrNull { it.height > 0 } ?: return
        list.prefHeight = list.items.size.coerceIn(3, 10) * cell.height + list.insets.top + list.insets.bottom
        // The dialog's window does not follow a change of the content's size after it is shown.
        list.scene.root.layout()
        val window = list.scene.window
        window.sizeToScene()
        // The dialog centred itself over its owner at the guessed size.
        dialog.owner?.let {
            window.x = it.x + (it.width - window.width) / 2
            window.y = it.y + (it.height - window.height) / 2
        }
        // After the resize, so that the preselected row is in view of the final viewport.
        list.scrollTo(list.selectionModel.selectedIndex)
    }

    /** The selected row; Ask is disabled without one and on a new session that cannot start. */
    private fun choice(): SessionChoice {
        val index = list.selectionModel.selectedIndex
        return if (index == newSessionIndex) SessionChoice.NewSession else SessionChoice.Existing(index)
    }
}
