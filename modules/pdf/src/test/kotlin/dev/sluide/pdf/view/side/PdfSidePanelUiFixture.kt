package dev.sluide.pdf.view.side

import dev.sluide.pdf.engine.OutlineItem
import dev.sluide.pdf.view.PdfFileView
import dev.sluide.pdf.view.PdfViewUiFixture
import dev.sluide.pdf.view.WorkPriority
import dev.sluide.pdf.view.wheel
import javafx.application.Platform
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.ListView
import javafx.scene.control.TabPane
import javafx.scene.control.ToggleButton
import javafx.scene.control.TreeCell
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeView
import javafx.scene.image.Image
import javafx.scene.image.ImageView
import javafx.scene.image.PixelFormat
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The side panel of the PDF view in a stage (ADR 0192): the panel's controls and helpers to find its cells, shared by
 * [PdfSidePanelUiTest] (the panel and the outline) and [PdfSideThumbnailsUiTest]. Each test ends without an error the FX
 * thread threw where JavaFX catches it.
 */
internal abstract class PdfSidePanelUiFixture : PdfViewUiFixture() {
    @TempDir
    protected lateinit var dir: Path

    protected fun toggle(view: PdfFileView) =
        fx {
            view.toolbar.node
                .lookupAll(".toggle-button")
                .filterIsInstance<ToggleButton>()
                .firstOrNull { it.tooltip?.text == "Side Panel" }
        }.let { assertNotNull(it, "no side panel toggle") }

    protected fun tabs(view: PdfFileView) =
        fx {
            view.split.left.children
                .firstOrNull() as? TabPane
        }.let { assertNotNull(it, "no side panel") }

    protected fun selectedTab(view: PdfFileView) = fx { tabs(view).selectionModel.selectedItem?.text }

    @Suppress("UNCHECKED_CAST")
    protected fun tree(view: PdfFileView) =
        fx { tabs(view).tabs[0].content.lookup(".pdf-outline") as TreeView<OutlineItem> }

    @Suppress("UNCHECKED_CAST")
    protected fun list(view: PdfFileView) = fx { tabs(view).tabs[1].content as ListView<Int> }

    /**
     * Waits until page 0 of [view] rendered and the side panel, if it opened, has laid out the control of its tab: it
     * opens in the step the document arrives in, and page 0 may render before the pulse that puts the panel in the scene.
     */
    protected fun awaitShown(view: PdfFileView) {
        awaitRendered(view, 0)
        await {
            val control = if (tabs(view).selectionModel.selectedIndex == 0) tree(view) else list(view)
            !view.split.leftShown.get() || (control.skin != null && control.height > 0)
        }
    }

    protected fun selectedTitle(view: PdfFileView) =
        fx {
            tree(view)
                .selectionModel.selectedItem
                ?.value
                ?.title
        }

    /** The laid-out cell of the item titled [title]. */
    @Suppress("UNCHECKED_CAST")
    protected fun cell(
        view: PdfFileView,
        title: String,
    ): TreeCell<OutlineItem> =
        settled {
            val tree = tree(view)
            tree.applyCss()
            tree.layout()
            tree
                .lookupAll(".tree-cell")
                .map { it as TreeCell<OutlineItem> }
                .firstOrNull { !it.isEmpty && it.isVisible && it.item?.title == title }
        }.let { assertNotNull(it, "no cell for $title") }

    /** [find] on the FX thread, again after up to 3 FX pulses (once on the FX thread): a cell may come a pulse late. */
    private fun <T : Any> settled(find: () -> T?): T? {
        repeat(3) {
            fx(find)?.let { return it }
            if (Platform.isFxApplicationThread()) return null
            WaitForAsyncUtils.waitForFxEvents()
        }
        return fx(find)
    }

    /** The laid-out cell of thumbnail [page], `null` if none shows it within 3 pulses. */
    @Suppress("UNCHECKED_CAST")
    protected fun thumbnail(
        view: PdfFileView,
        page: Int,
    ): ListCell<Int>? =
        settled {
            val list = list(view)
            list.applyCss()
            list.layout()
            list
                .lookupAll(".list-cell")
                .map { it as ListCell<Int> }
                .firstOrNull { !it.isEmpty && it.isVisible && it.index == page }
        }

    protected fun imageOf(cell: ListCell<Int>): Image? = fx { imageOnFx(cell) }

    protected fun imageOnFx(cell: ListCell<Int>): Image? = (cell.lookup(".pdf-thumbnail-image") as? ImageView)?.image

    protected fun pixels(image: Image): IntArray =
        fx {
            val width = image.width.toInt()
            val height = image.height.toInt()
            IntArray(width * height).also {
                image.pixelReader.getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), it, 0, width)
            }
        }

    protected fun titles(items: List<TreeItem<OutlineItem>>): List<String> = items.map { it.value.title }

    protected fun click(
        button: MouseButton = MouseButton.PRIMARY,
        count: Int = 1,
    ) = MouseEvent(
        MouseEvent.MOUSE_CLICKED,
        5.0,
        5.0,
        5.0,
        5.0,
        button,
        count,
        false,
        false,
        false,
        false,
        button == MouseButton.PRIMARY,
        false,
        button == MouseButton.SECONDARY,
        false,
        false,
        true,
        null,
    )

    /** What the FX thread threw where JavaFX catches it (listeners): each test ends with none. */
    private val fxErrors = mutableListOf<Throwable>()
    private var fxHandler: Thread.UncaughtExceptionHandler? = null

    @BeforeEach
    fun catchFxErrors() =
        fx {
            val thread = Thread.currentThread()
            fxHandler = thread.uncaughtExceptionHandler
            thread.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, error -> fxErrors += error }
        }

    @AfterEach
    fun noFxErrors() {
        fx { Thread.currentThread().uncaughtExceptionHandler = fxHandler }
        assertEquals(emptyList(), fxErrors.map { it.toString() })
    }

    /** The visible cells of [view]'s outline without an item. */
    protected fun emptyCell(view: PdfFileView): Node =
        fx {
            val tree = tree(view)
            tree.applyCss()
            tree.layout()
            tree.lookupAll(".tree-cell").first { (it as TreeCell<*>).isEmpty && it.isVisible }
        }

    protected fun placeholder(view: PdfFileView) =
        fx { tabs(view).tabs[0].content.lookup(".pdf-outline-placeholder") as Label }

    protected fun focusOwner(): Node? = fx { stage.scene.focusOwner }

    /** Wheel-scrolls the pages of [view] down until [page] is the current page. */
    protected fun wheelTo(
        view: PdfFileView,
        page: Int,
    ) {
        repeat(200) {
            if (fx { view.currentPage.get() } >= page) return
            fx {
                val slot = view.pageColumn.pageSlots.getValue(view.currentPage.get())
                val centre = slot.localToScene(slot.layoutBounds)
                Event.fireEvent(slot, wheel(centre.centerX, centre.centerY, -40.0))
            }
        }
    }

    /** The thumbnail renders queued on the render worker of [view]. */
    protected fun queuedThumbnails(view: PdfFileView): Int = fx { queuedThumbnailsOnFx(view) }

    /** The pages of the thumbnail cells laid out and visible. */
    protected fun thumbnailsShown(view: PdfFileView): Set<Int> =
        fx {
            list(view)
                .lookupAll(".list-cell")
                .map { it as ListCell<*> }
                .filter { !it.isEmpty && it.isVisible }
                .map { it.index }
                .toSet()
        }

    /** The renders other than thumbnails queued on the render worker of [view]. */
    protected fun queuedPageRenders(view: PdfFileView): Int =
        fx {
            var queued = 0
            view.renderWorker.cancelQueued { job ->
                if (job.priority != WorkPriority.THUMBNAIL) queued++
                false
            }
            queued
        }

    protected fun queuedThumbnailsOnFx(view: PdfFileView): Int {
        var queued = 0
        view.renderWorker.cancelQueued { job ->
            if (job.priority == WorkPriority.THUMBNAIL) queued++
            false
        }
        return queued
    }

    protected fun replace(
        file: Path,
        with: Path,
    ) {
        Files.copy(with, file, StandardCopyOption.REPLACE_EXISTING)
        Files.setLastModifiedTime(file, FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 10_000))
    }
}
