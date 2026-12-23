package dev.sluide.editors.preview

import javafx.scene.control.Alert
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.stage.Window
import java.nio.file.Path

/**
 * Called by the page's script: `sluideBridge.open(href)` when a link is clicked, `sluideBridge.openNode(id)` when a
 * linked node of a diagram is clicked (`data-node-links`), `sluideBridge.zoomed` when the zoom changed,
 * `sluideBridge.problem(message)` when the page's script found after an in-place update that the new text does not
 * parse and brought the last valid drawing back (Mermaid), `sluideBridge.maximize(index)` when the Maximize icon of the
 * figure at that index of the page's list ([figures]) is clicked, the index valid only during the call, and
 * `sluideBridge.figuresChanged()` when the page's figures or their states may have changed without an update of the
 * view's (a diagram was drawn, an image loaded, a `<details>` opened or closed, the view resized or zoomed; it can come
 * often). Public members only, as the page's script reaches them by reflection.
 */
internal class PageBridge(
    private val openLink: (String) -> Unit,
    private val nodeClicked: (String) -> Unit,
    private val zoomChanged: (Double, Boolean) -> Unit,
    private val problemFound: (String) -> Unit,
    private val figureClicked: (Int) -> Unit,
    private val figuresUpdated: () -> Unit,
) {
    fun open(href: String) = openLink(href)

    fun openNode(id: String) = nodeClicked(id)

    fun problem(message: String) = problemFound(message)

    fun maximize(index: Int) = figureClicked(index)

    fun figuresChanged() = figuresUpdated()

    fun zoomed(
        scale: Double,
        fitted: Boolean,
    ) = zoomChanged(scale, fitted)
}

/** Asks, owned by [owner], whether to run the scripts of [file], which can read the files in [root]; blocks. */
internal fun showScriptsWarning(
    root: Path,
    file: Path,
    owner: Window?,
): Boolean {
    val run = ButtonType("Run Scripts", ButtonBar.ButtonData.OK_DONE)
    val alert =
        Alert(
            Alert.AlertType.WARNING,
            "The page's scripts can read the files in $root (except hidden ones) and send them to the web. " +
                "Run them only for pages you trust.",
            run,
            ButtonType.CANCEL,
        ).apply {
            owner?.let(::initOwner)
            title = "Run Scripts"
            headerText = "Run the scripts of ${file.fileName}?"
        }
    return alert.showAndWait().orElse(ButtonType.CANCEL) == run
}
