package dev.sluide.editors.markdown.editing.images

import javafx.application.Platform
import javafx.event.ActionEvent
import javafx.geometry.Insets
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar.ButtonData
import javafx.scene.control.ButtonType
import javafx.scene.control.Dialog
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.GridPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import javafx.stage.DirectoryChooser
import javafx.stage.FileChooser
import javafx.stage.Window
import java.io.File
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

private const val TITLE = "Paste Image"

/** The real dialogs of the image features: plain JavaFX dialogs and choosers owned by the editor's window. */
internal class FxImageDialogs : ImageDialogs {
    override fun askPasteTarget(
        owner: Window?,
        defaults: PasteDefaults,
        resolve: (name: String, folderText: String) -> TargetResult,
    ): PasteTarget? = pasteImageDialog(owner, defaults, resolve, ::chooseFolder).showAndWait().orElse(null)

    override fun chooseImageFile(
        owner: Window?,
        initialFolder: Path,
    ): Path? {
        val patterns = imageExtensions().flatMap { listOf("*.$it", "*.${it.uppercase()}") }
        val chooser =
            FileChooser().apply {
                title = "Insert Image"
                initialDirectory = existingFolder(initialFolder)
                extensionFilters += FileChooser.ExtensionFilter("Images", patterns)
                extensionFilters += FileChooser.ExtensionFilter("All files", "*.*")
            }
        return chooser.showOpenDialog(owner)?.toPath()
    }

    override fun showError(
        owner: Window?,
        message: String,
    ) = alert(Alert.AlertType.ERROR, owner, message)

    override fun showInfo(
        owner: Window?,
        message: String,
    ) = alert(Alert.AlertType.INFORMATION, owner, message)

    private fun alert(
        type: Alert.AlertType,
        owner: Window?,
        message: String,
    ) {
        Alert(type)
            .apply {
                initOwner(owner)
                title = TITLE
                headerText = null
                contentText = message
            }.showAndWait()
    }

    private fun chooseFolder(
        owner: Window?,
        initial: Path,
    ): Path? =
        DirectoryChooser()
            .apply {
                title = "Image Folder"
                initialDirectory = existingFolder(initial)
            }.showDialog(owner)
            ?.toPath()
}

/** The nearest folder at or above [folder] that exists, as a file for the choosers; null if none. */
internal fun existingFolder(folder: Path): File? {
    var candidate: Path? = folder
    while (candidate != null && !Files.isDirectory(candidate)) candidate = candidate.parent
    return candidate?.toFile()
}

/**
 * The paste-image dialog (ADR 0206): a Name and a Folder field, the Folder with a Choose… button ([chooseFolder] gets the
 * folder the typed text names and returns the picked one). Save and Insert asks [resolve]; while it answers
 * [TargetResult.Invalid] the dialog stays open with the message under the fields. The result is the resolved target.
 */
internal fun pasteImageDialog(
    owner: Window?,
    defaults: PasteDefaults,
    resolve: (name: String, folderText: String) -> TargetResult,
    chooseFolder: (owner: Window?, initial: Path) -> Path?,
): Dialog<PasteTarget> {
    val dialog = Dialog<PasteTarget>()
    dialog.initOwner(owner)
    dialog.title = TITLE
    dialog.headerText = null
    val save = ButtonType("Save and Insert", ButtonData.OK_DONE)
    dialog.dialogPane.buttonTypes.addAll(save, ButtonType.CANCEL)

    val nameField = TextField(defaults.name).apply { id = "paste-image-name" }
    val folderField =
        TextField(folderText(defaults.folder, defaults.projectFolder)).apply {
            id = "paste-image-folder"
            prefColumnCount = 28
        }
    val problem =
        Label().apply {
            id = "paste-image-problem"
            styleClass += "paste-image-problem"
            isWrapText = true
            visibleProperty().bind(textProperty().isNotEmpty)
            managedProperty().bind(visibleProperty())
        }
    val base = defaults.projectFolder ?: defaults.folder
    val choose =
        Button("Choose…").apply {
            id = "paste-image-choose"
            isFocusTraversable = false
            setOnAction {
                val typed =
                    try {
                        base.resolve(folderField.text.trim().ifEmpty { "." }).normalize()
                    } catch (_: InvalidPathException) {
                        base
                    }
                chooseFolder(dialog.dialogPane.scene?.window, typed)?.let {
                    folderField.text = folderText(it, defaults.projectFolder)
                }
            }
        }
    nameField.textProperty().subscribe { _ -> problem.text = "" }
    folderField.textProperty().subscribe { _ -> problem.text = "" }

    val grid =
        GridPane().apply {
            hgap = 8.0
            vgap = 8.0
            padding = Insets(8.0, 0.0, 0.0, 0.0)
            add(Label("Name"), 0, 0)
            add(nameField, 1, 0, 2, 1)
            add(Label("Folder"), 0, 1)
            add(folderField, 1, 1)
            add(choose, 2, 1)
            add(HBox(problem), 1, 2, 2, 1)
            GridPane.setHgrow(folderField, Priority.ALWAYS)
            GridPane.setHgrow(nameField, Priority.ALWAYS)
        }
    dialog.dialogPane.content = grid
    dialog.dialogPane.minHeight = Region.USE_PREF_SIZE
    PasteImageStyles.url?.let { dialog.dialogPane.stylesheets += it }

    var chosen: PasteTarget? = null
    dialog.dialogPane.lookupButton(save).addEventFilter(ActionEvent.ACTION) { event ->
        when (val result = resolve(nameField.text, folderField.text)) {
            is TargetResult.Valid -> {
                chosen = result.target
            }

            is TargetResult.Invalid -> {
                problem.text = result.message
                event.consume()
            }
        }
    }
    dialog.setResultConverter { if (it == save) chosen else null }
    dialog.setOnShown {
        Platform.runLater {
            nameField.requestFocus()
            nameField.selectRange(0, defaults.name.removeSuffix(".png").length)
        }
    }
    return dialog
}

private object PasteImageStyles {
    val url: String? = PasteImageStyles::class.java.getResource("paste-image.css")?.toExternalForm()
}
