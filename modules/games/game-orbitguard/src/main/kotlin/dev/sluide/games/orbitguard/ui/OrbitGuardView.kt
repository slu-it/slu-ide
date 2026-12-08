package dev.sluide.games.orbitguard.ui

import dev.sluide.editors.core.FocusWhenShown
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.games.common.GameZoomPreferences
import dev.sluide.games.common.SessionState
import dev.sluide.games.common.ZoomRange
import dev.sluide.games.common.ui.GameZoomControls
import dev.sluide.games.common.ui.PauseOverlay
import dev.sluide.games.common.ui.RealtimeLoop
import dev.sluide.games.common.ui.focusBoardOnPress
import dev.sluide.games.orbitguard.Difficulty
import dev.sluide.games.orbitguard.KeyAction
import dev.sluide.games.orbitguard.OrbitGuardModel
import dev.sluide.games.orbitguard.keyAction
import javafx.scene.Node
import javafx.scene.control.Alert
import javafx.scene.control.Alert.AlertType
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar.ButtonData
import javafx.scene.control.ButtonType
import javafx.scene.control.Label
import javafx.scene.control.MenuButton
import javafx.scene.control.RadioMenuItem
import javafx.scene.control.ToggleGroup
import javafx.scene.control.Tooltip
import javafx.scene.input.KeyEvent
import javafx.scene.layout.BorderPane
import javafx.scene.layout.HBox
import javafx.scene.layout.StackPane
import org.kordamp.ikonli.javafx.FontIcon
import java.util.Locale

/**
 * The Orbit Guard tab: toolbar, the field with the pause overlay, and the status line. It only shows [model] and
 * forwards input; the view that shows a model owns its callback until [dispose].
 */
internal class OrbitGuardView(
    private val model: OrbitGuardModel,
    zoomPreferences: GameZoomPreferences,
) {
    val canvas = FieldCanvas(model)
    val newGameButton = Button("New Game")
    val difficultyMenu = MenuButton().apply { id = "og-difficulty" }
    val pauseButton = Button()
    val status = Label().apply { styleClass += "og-status" }

    /** Asks whether to abandon the running game of [score]; replaced in tests. */
    internal var confirmAbandon: (title: String, verb: String, score: Int) -> Boolean = ::askAbandon

    private val pauseOverlay = PauseOverlay { board.requestFocus() }

    /** The focusable field area: the canvas under the pause overlay. */
    val board: StackPane =
        StackPane(canvas, pauseOverlay.node).apply {
            styleClass += "og-board"
            isFocusTraversable = true
            setMinSize(0.0, 0.0)
        }

    internal val overlay: Node get() = pauseOverlay.node

    private val difficultyGroup = ToggleGroup()
    private val difficultyItems =
        Difficulty.entries.associateWith { difficulty ->
            RadioMenuItem(difficulty.label).apply {
                toggleGroup = difficultyGroup
                setOnAction { chooseDifficulty(difficulty) }
            }
        }

    internal val zoomControls =
        GameZoomControls(ZoomRange.UP_TO_FIT, zoomPreferences.zoom(GAME_ID, ZoomRange.UP_TO_FIT)) {
            zoomPreferences.setZoom(GAME_ID, it)
        }

    val node: Node =
        BorderPane().apply {
            styleClass += "orbit-guard"
            stylesheets +=
                checkNotNull(OrbitGuardView::class.java.getResource("/dev/sluide/games/orbitguard/orbit-guard.css"))
                    .toExternalForm()
            top = toolbar()
            center = board
            bottom = HBox(status).apply { styleClass += "og-status-bar" }
        }

    private val focusBoard = FocusWhenShown()
    internal val loop = RealtimeLoop(board, model.session) { canvas.redraw() }

    private val installedChange: () -> Unit = ::refresh

    init {
        canvas.widthProperty().bind(board.widthProperty())
        canvas.heightProperty().bind(board.heightProperty())
        canvas.isManaged = false
        board.setOnKeyPressed(::keyPressed)
        board.setOnKeyReleased(::keyReleased)
        board.setOnMousePressed { board.requestFocus() }
        // The editor area focuses the tab's content; the keys belong to the board.
        node.focusedProperty().addListener { _, _, focused -> if (focused) focusBoard.request(board) }
        focusBoardOnPress(node, board)
        zoomControls.zoom.subscribe { zoom -> canvas.zoom = zoom.toDouble() }
        zoomControls.install(node)
        model.onChange = installedChange
        refresh()
    }

    private fun toolbar(): Node {
        newGameButton.apply {
            graphic = FontIcon("mdi2r-refresh").apply { iconSize = ICON_SIZE }
            isFocusTraversable = false
            tooltip = Tooltip("New Game (F2)")
            setOnAction { newGame() }
        }
        difficultyMenu.apply {
            isFocusTraversable = false
            items.setAll(difficultyItems.values)
        }
        pauseButton.apply {
            isFocusTraversable = false
            tooltip = Tooltip("Pause or resume (P)")
            setOnAction {
                board.requestFocus()
                model.togglePause()
            }
        }
        return WrappingToolbar().apply {
            leading.setAll(ToolbarGroup(listOf(newGameButton, difficultyMenu, pauseButton)))
            trailing.setAll(zoomControls.node)
            styleClass += "og-toolbar"
        }
    }

    private fun refresh() {
        difficultyMenu.text = model.difficulty.label
        difficultyItems.getValue(model.difficulty).isSelected = true
        pauseButton.text = model.pauseButtonText
        pauseButton.isDisable = !model.session.canPause
        pauseOverlay.show(model.session.state == SessionState.PAUSED, model.pauseHint)
        status.text = model.statusText
        loop.update()
        // A running loop draws every frame anyway.
        if (!loop.isRunning) canvas.redraw()
    }

    private fun newGame() {
        if (model.needsConfirmToAbandon && !confirmAbandon("New Game", "New Game", model.game.score)) {
            board.requestFocus()
            return
        }
        model.newGame()
        board.requestFocus()
    }

    private fun chooseDifficulty(difficulty: Difficulty) {
        if (difficulty != model.difficulty) {
            val cancelled =
                model.needsConfirmToAbandon &&
                    !confirmAbandon("Change Difficulty", "Change Difficulty", model.game.score)
            if (cancelled) {
                difficultyItems.getValue(model.difficulty).isSelected = true
            } else {
                model.chooseDifficulty(difficulty)
            }
        }
        board.requestFocus()
    }

    private fun keyPressed(event: KeyEvent) {
        val action =
            keyAction(event.code, event.isShortcutDown || event.isAltDown || event.isControlDown || event.isMetaDown)
                ?: return
        if (action == KeyAction.NEW_GAME) newGame() else model.keyPressed(action)
        event.consume()
    }

    private fun keyReleased(event: KeyEvent) {
        val action = keyAction(event.code, false) ?: return
        model.keyReleased(action)
        event.consume()
    }

    /** The model stops notifying this view (unless a newer view has taken it over). */
    fun dispose() {
        focusBoard.cancel()
        if (model.onChange === installedChange) {
            // A closing tab pauses whatever order the editor area removes and disposes it in; a view that has
            // been taken over leaves the game to the new one.
            model.session.focusChanged(false)
            model.onChange = {}
        }
        loop.dispose()
        canvas.dispose()
    }

    private fun askAbandon(
        title: String,
        verb: String,
        score: Int,
    ): Boolean {
        val confirm = ButtonType(verb, ButtonData.OK_DONE)
        val alert =
            Alert(
                AlertType.CONFIRMATION,
                "Its score of ${String.format(Locale.ROOT, "%,d", score)} is lost; the best score is kept.",
                confirm,
                ButtonType.CANCEL,
            ).apply {
                this.title = title
                headerText = "Abandon this game?"
                node.scene?.window?.let { initOwner(it) }
            }
        (alert.dialogPane.lookupButton(confirm) as Button).isDefaultButton = false
        (alert.dialogPane.lookupButton(ButtonType.CANCEL) as Button).isDefaultButton = true
        return alert.showAndWait().orElse(ButtonType.CANCEL) == confirm
    }

    private companion object {
        const val GAME_ID = "orbitGuard"
        const val ICON_SIZE = 16
    }
}
