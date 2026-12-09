package dev.sluide.editors.markupediting

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.showSourceChooser
import dev.sluide.editors.markupediting.images.Background
import dev.sluide.editors.markupediting.images.ChoicePopup
import dev.sluide.editors.markupediting.images.EditorImages
import dev.sluide.editors.markupediting.images.FxImageDialogs
import dev.sluide.editors.markupediting.images.IMAGE_LIMIT
import dev.sluide.editors.markupediting.images.ImageClipboard
import dev.sluide.editors.markupediting.images.ImageDialogs
import dev.sluide.editors.markupediting.images.RememberedImageFolder
import dev.sluide.editors.markupediting.images.SystemImageClipboard
import dev.sluide.editors.markupediting.images.TaskBackground
import dev.sluide.projectdata.ProjectDataStore
import javafx.scene.control.MenuItem
import java.nio.file.Path
import java.time.Clock
import java.util.IdentityHashMap
import java.util.concurrent.ExecutorService

/**
 * The image features of one window's markup editors (ADR 0206, 0211): Insert Image… with its chooser, the paste of a
 * clipboard image with its dialog, and file drops. Everything that opens or reads outside the editor goes through the
 * seams: [dialogs], [background], [clipboard] and [chooser]. [limit] is the scan's file cap. FX thread.
 */
class ImageSupport internal constructor(
    internal val projectFolder: () -> Path?,
    internal val folders: RememberedImageFolder,
    internal val dialogs: ImageDialogs,
    internal val background: Background,
    internal val clipboard: ImageClipboard = SystemImageClipboard,
    internal val clock: Clock = Clock.systemDefaultZone(),
    internal val chooser: ChoicePopup = ::showSourceChooser,
    internal val limit: Int = IMAGE_LIMIT,
    /** Where pasted images are saved: apart from [background], so that a scan never delays a paste. */
    internal val saves: Background = background,
) {
    /**
     * The image features over the real dialogs, the system clipboard and the source chooser: the folder of the last
     * pasted image is remembered in [projectData], the scans run on [scans] and the saves on [saves], each as a task
     * of [tasks]. The caller owns both executors and shuts them down.
     */
    constructor(
        projectFolder: () -> Path?,
        projectData: ProjectDataStore,
        tasks: BackgroundTasks,
        scans: ExecutorService,
        saves: ExecutorService,
    ) : this(
        projectFolder,
        RememberedImageFolder(projectData),
        FxImageDialogs(),
        TaskBackground(tasks, scans),
        saves = TaskBackground(tasks, saves),
    )

    private val attached = IdentityHashMap<ExtensibleCodeEditor, EditorImages>()

    /**
     * Adds the paste and drop handlers to [editor], whose links [syntax] writes; the handle removes them and drops
     * results still on their way.
     */
    internal fun attach(
        editor: ExtensibleCodeEditor,
        syntax: LinkSyntax,
    ): AutoCloseable {
        val images = EditorImages(editor, this, syntax)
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
