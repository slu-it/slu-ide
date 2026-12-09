package dev.sluide.editors.markupediting.images

import dev.sluide.clipboardimages.UnreadableClipboardImage
import dev.sluide.clipboardimages.defaultImageName
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.core.PasteHandler
import dev.sluide.editors.intelligence.SourceChoice
import dev.sluide.editors.markupediting.ImageSupport
import dev.sluide.editors.markupediting.LinkSyntax
import javafx.scene.control.IndexRange
import javafx.scene.control.MenuItem
import javafx.stage.Window
import java.nio.file.Files
import java.nio.file.Path

/**
 * The image features of one markup [editor] (ADR 0206, 0211), whose links [syntax] writes. Set [closed] when the editor
 * goes: results of work that was still running are dropped then, as are those that arrive while the editor cannot be
 * edited, and a scan stops. Every insert is the user's edit at the caret: it replaces the selection and puts the caret
 * behind the text.
 */
internal class EditorImages(
    private val editor: ExtensibleCodeEditor,
    private val support: ImageSupport,
    private val syntax: LinkSyntax,
) {
    @Volatile var closed = false

    /** Whether a scan for this editor is running: a second Insert Image… meanwhile does nothing. */
    @Volatile private var scanning = false

    private val documentFile: Path get() =
        editor.file.value
            .toAbsolutePath()
            .normalize()
    private val documentFolder: Path get() = documentFile.resolveSibling("")

    /** The project folder when the document is inside it. */
    private fun project(): Path? {
        val folder = support.projectFolder() ?: return null
        return folder.toAbsolutePath().normalize().takeIf { documentFile.startsWith(it) }
    }

    private fun owner(): Window? = editor.popupOwner?.scene?.window

    private fun usable() = !closed && editor.canApplyEdits

    /** The image [file] at the caret, as a block image when nothing but whitespace stays beside it on its line. */
    private fun insertImageAtCaret(
        file: Path,
        folder: Path,
    ) {
        if (!usable()) return
        val selection = editor.selection
        val block = onOwnLine(editor.text, selection.start, selection.end)
        val text = syntax.image(imageName(file), file, folder, block)
        val end = selection.start + text.length
        editor.applyEdits(listOf(OffsetEdit(selection.start, selection.end, text)), IndexRange(end, end))
    }

    // Insert Image…

    /**
     * Scans the project off the FX thread, then opens the chooser over the result: `showSourceChooser` takes a fixed
     * list, so the rows (and the cap note) must be known before it opens (ADR 0206).
     */
    fun insertImage() {
        if (!usable() || scanning) return
        scanning = true
        val folder = documentFolder
        val root = project() ?: folder
        support.background.run(
            "Scanning images",
            true,
            { cancelled -> scanImages(root, folder, support.limit) { cancelled() || closed } },
            { scanning = false },
        ) { scan ->
            if (usable()) showChoices(scan, folder)
        }
    }

    private fun showChoices(
        scan: ImageScan,
        folder: Path,
    ) {
        val choices = imageChoices(scan, folder)
        val rows =
            listOf(SourceChoice("Browse…", "Choose a file on disk")) + choices.map { SourceChoice(it.label, it.detail) }
        val placeholder = if (scan.capped) cappedPlaceholder(support.limit) else "No image matches"
        support.chooser(editor, rows, null, placeholder) { index ->
            val file =
                if (index == 0) {
                    support.dialogs.chooseImageFile(owner(), folder)
                } else {
                    choices[index - 1].file
                }
            file?.let { insertImageAtCaret(it.toAbsolutePath().normalize(), folder) }
        }
    }

    // Paste

    val pasteHandler =
        object : PasteHandler {
            override fun canPasteWithoutText(): Boolean = support.clipboard.hasImage()

            override fun paste(): Boolean {
                if (!usable() || support.clipboard.hasText() || !support.clipboard.hasImage()) return false
                pasteImage()
                return true
            }
        }

    fun pasteImageItem(): MenuItem =
        MenuItem("Paste Image…").apply {
            isDisable = !editor.canApplyEdits
            setOnAction { pasteImage() }
        }

    /** Asks for name and folder, writes the clipboard image as PNG off the FX thread and inserts its link. */
    private fun pasteImage() {
        if (!usable()) return
        val image =
            try {
                support.clipboard.image() ?: return
            } catch (e: UnreadableClipboardImage) {
                support.dialogs.showError(owner(), e.message.toString())
                return
            }
        val project = project()
        val folder = documentFolder
        val defaults =
            PasteDefaults(
                defaultImageName(support.clock),
                project?.let(support.folders::recall) ?: folder,
                project,
            )
        val base = project ?: folder
        val target =
            support.dialogs.askPasteTarget(owner(), defaults) { name, text -> resolveTarget(name, text, base) }
                ?: return
        support.saves.run(
            "Saving pasted image",
            false,
            {
                saveImage(target.folder, target.name, image).also {
                    if (it is SaveOutcome.Saved && project != null) support.folders.remember(project, target.folder)
                }
            },
        ) { outcome -> saved(outcome, folder) }
    }

    private fun saved(
        outcome: SaveOutcome,
        folder: Path,
    ) {
        when (outcome) {
            is SaveOutcome.Saved -> {
                if (usable()) {
                    insertImageAtCaret(outcome.file, folder)
                } else {
                    support.dialogs.showInfo(owner(), "The image was saved as ${outcome.file}, without a link.")
                }
            }

            is SaveOutcome.Failed -> {
                if (!closed) support.dialogs.showError(owner(), outcome.message)
            }
        }
    }

    // Drops

    /**
     * Links for the dropped [files] at [offset], images as block images when nothing but whitespace is on the line
     * there; false when the editor cannot be edited.
     */
    fun drop(
        files: List<Path>,
        offset: Int,
    ): Boolean {
        if (!usable() || files.isEmpty()) return false
        val block = onOwnLine(editor.text, offset, offset)
        val text =
            dropLinks(files.map { it.toAbsolutePath().normalize() }, documentFolder, syntax, block, Files::isDirectory)
        return editor.applyEdits(
            listOf(OffsetEdit(offset, offset, text)),
            IndexRange(offset + text.length, offset + text.length),
        )
    }
}
