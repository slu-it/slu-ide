package dev.sluide.editors.markdown.editing.images

import dev.sluide.clipboardimages.ClipboardImage
import dev.sluide.clipboardimages.SystemClipboardImages
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.SourceChoice
import javafx.scene.input.Clipboard
import javafx.stage.Window
import java.nio.file.Path

/** What the image features read of the clipboard, so that tests need no system clipboard. */
internal interface ImageClipboard {
    fun hasText(): Boolean

    fun hasImage(): Boolean

    /** The pixels of the image; null if none; fails with `UnreadableClipboardImage`. */
    fun image(): ClipboardImage?
}

internal object SystemImageClipboard : ImageClipboard {
    override fun hasText(): Boolean = Clipboard.getSystemClipboard().hasString()

    override fun hasImage(): Boolean = SystemClipboardImages.hasImage()

    override fun image(): ClipboardImage? = SystemClipboardImages.image()
}

/**
 * Every dialog and file chooser of the image features (ADR 0084), so that tests never show a real one. FX thread; each
 * call returns when the user is done. [owner] is the editor's window, if it has one.
 */
internal interface ImageDialogs {
    /**
     * Asks for the name and folder of a pasted image, starting with [defaults]. The dialog stays open while [resolve]
     * (the typed name, the typed folder) is [TargetResult.Invalid], showing its message; null when cancelled.
     */
    fun askPasteTarget(
        owner: Window?,
        defaults: PasteDefaults,
        resolve: (name: String, folderText: String) -> TargetResult,
    ): PasteTarget?

    /** An image file picked on disk, starting in [initialFolder]; null when cancelled. */
    fun chooseImageFile(
        owner: Window?,
        initialFolder: Path,
    ): Path?

    fun showError(
        owner: Window?,
        message: String,
    )

    fun showInfo(
        owner: Window?,
        message: String,
    )
}

/** Work off the FX thread (ADR 0060, 0061). */
internal interface Background {
    /**
     * Runs [work] on a worker thread as a task named [name], then [done] with its result on the FX thread. With
     * [cancellable] the task can be cancelled (its row shows a cancel button): [work] sees it as `cancelled()` and
     * [done] is not called. [finished] runs on the FX thread when the run is over in any way (after [done], or instead
     * of it when cancelled or failed).
     */
    fun <T> run(
        name: String,
        cancellable: Boolean,
        work: (cancelled: () -> Boolean) -> T,
        finished: () -> Unit = {},
        done: (T) -> Unit,
    )
}

/** Shows [SourceChoice]s at an editor and calls back with the index taken; `showSourceChooser`'s shape. */
internal typealias ChoicePopup = (
    editor: ExtensibleCodeEditor,
    choices: List<SourceChoice>,
    selected: Int?,
    placeholder: String,
    onChoose: (Int) -> Unit,
) -> Unit
