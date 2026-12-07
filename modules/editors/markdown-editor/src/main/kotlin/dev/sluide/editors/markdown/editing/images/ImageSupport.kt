package dev.sluide.editors.markdown.editing.images

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.showSourceChooser
import javafx.scene.control.MenuItem
import java.nio.file.Path
import java.time.Clock
import java.util.IdentityHashMap
import java.util.Locale

/**
 * The image features of one window's Markdown editors (ADR 0206): Insert Image… with its chooser, the paste of a
 * clipboard image with its dialog, and file drops. Everything that opens or reads outside the editor goes through the
 * seams: [dialogs], [background], [clipboard] and [chooser]. [limit] is the scan's file cap. FX thread.
 */
internal class ImageSupport(
    val projectFolder: () -> Path?,
    val folders: RememberedImageFolder,
    val dialogs: ImageDialogs,
    val background: Background,
    val clipboard: ImageClipboard = SystemImageClipboard,
    val clock: Clock = Clock.systemDefaultZone(),
    val chooser: ChoicePopup = ::showSourceChooser,
    val limit: Int = IMAGE_LIMIT,
    /** Where pasted images are saved: apart from [background], so that a scan never delays a paste. */
    val saves: Background = background,
) {
    private val attached = IdentityHashMap<ExtensibleCodeEditor, EditorImages>()

    /** Adds the paste and drop handlers to [editor]; the handle removes them and drops results still on their way. */
    fun attach(editor: ExtensibleCodeEditor): AutoCloseable {
        val images = EditorImages(editor, this)
        attached[editor] = images
        val handles = listOf(editor.addPasteHandler(images.pasteHandler), editor.addFileDropHandler(images::drop))
        return AutoCloseable {
            images.closed = true
            attached.remove(editor, images)
            handles.asReversed().forEach(AutoCloseable::close)
        }
    }

    /** Insert Image… for [editor]; nothing for an editor that is not attached. */
    fun insertImage(editor: ExtensibleCodeEditor) {
        attached[editor]?.insertImage()
    }

    /** The Insert submenu's Paste Image… for [editor], while the clipboard holds an image. */
    fun insertItems(editor: ExtensibleCodeEditor): List<MenuItem> {
        val images = attached[editor] ?: return emptyList()
        return if (clipboard.hasImage()) listOf(images.pasteImageItem()) else emptyList()
    }
}

/** The placeholder of the image chooser when the scan stopped at [limit] files and nothing matches. */
internal fun cappedPlaceholder(limit: Int): String = "First ${"%,d".format(Locale.ROOT, limit)} images: none matches"
