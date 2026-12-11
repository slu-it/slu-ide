package dev.sluide.pdf.view.side

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.pdf.PanelPdfs
import dev.sluide.pdf.TestPdfs
import dev.sluide.pdf.engine.PageTarget
import dev.sluide.pdf.view.keyPress
import dev.sluide.pdf.view.wheel
import javafx.event.Event
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.image.Image
import javafx.scene.image.ImageView
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.scene.layout.Region
import javafx.scene.layout.VBox
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The Thumbnails tab of the PDF view's side panel: what needs a scene (painting, the cells shown, the focus, the renders
 * queued for them). The thumbnails' book-keeping is [ThumbnailCacheTest]'s.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class PdfSideThumbnailsUiTest : PdfSidePanelUiFixture() {
    @Start
    fun start(stage: Stage) = startStage(stage)

    @Test
    fun `thumbnails paint their pages, follow the current page, and a click or Enter jumps`() {
        val view = open(PanelPdfs.sideNoOutline)
        awaitRendered(view, 0)
        fx { toggle(view).isSelected = true }
        assertTrue(fx { view.split.leftShown.get() })
        await { thumbnail(view, 0)?.let(::imageOf) != null && thumbnail(view, 1)?.let(::imageOf) != null }
        val painted = paint()
        for (page in 0..1) {
            val paper = fx { thumbnail(view, page)!!.lookup(".pdf-thumbnail-page") }
            assertTrue(colours(painted, fx { paper.localToScene(paper.layoutBounds) }).any { !it.isWhite() })
        }
        assertEquals("2", fx { (thumbnail(view, 1)!!.lookup(".pdf-thumbnail-number") as Label).text })
        // "Page 1" and "Page 2": each thumbnail is the image of its own page.
        val first = checkNotNull(imageOf(checkNotNull(thumbnail(view, 0))))
        val second = checkNotNull(imageOf(checkNotNull(thumbnail(view, 1))))
        assertFalse(pixels(first).contentEquals(pixels(second)))
        // A cell reused for page 1 again shows page 1's image, kept in the cache.
        fx { list(view).scrollTo(PanelPdfs.SIDE_PAGES - 1) }
        await { thumbnail(view, PanelPdfs.SIDE_PAGES - 1)?.let(::imageOf) != null }
        fx { list(view).scrollTo(0) }
        assertSame(first, imageOf(checkNotNull(thumbnail(view, 0))))
        val cell = checkNotNull(thumbnail(view, 0))
        fx {
            val content = cell.lookup(".pdf-thumbnail") as VBox
            val paper = cell.lookup(".pdf-thumbnail-page") as Region
            val image = cell.lookup(".pdf-thumbnail-image") as ImageView
            // A letter page, 120 wide, on paper of its size, centred above its number.
            assertEquals(120.0, paper.width, 0.5)
            assertEquals(120.0 * 792 / 612, paper.height, 1.0)
            assertEquals(120.0, image.fitWidth, 0.5)
            assertEquals(120.0 * 792 / 612, image.fitHeight, 1.0)
            assertEquals(4.0, content.spacing)
            assertEquals(content.width / 2, paper.boundsInParent.centerX, 1.0)
            // Rendered at the thumbnail's width times the screen's output scale.
            assertEquals(120.0 * stage.outputScaleX, checkNotNull(image.image).width, 1.0)
        }
        assertEquals(0, fx { list(view).selectionModel.selectedIndex })
        fx { view.scrollTo(PageTarget(15)) }
        assertEquals(15, fx { list(view).selectionModel.selectedIndex })
        assertNotNull(thumbnail(view, 15), "the list did not scroll to the current page")
        assertEquals(15, fx { view.currentPage.get() })
        fx {
            list(view).selectionModel.select(14)
            Event.fireEvent(list(view), keyPress(KeyCode.UP))
        }
        assertEquals(13, fx { list(view).selectionModel.selectedIndex })
        assertEquals(15, fx { view.currentPage.get() })
        fx { Event.fireEvent(list(view), keyPress(KeyCode.ENTER)) }
        assertEquals(13, fx { view.currentPage.get() })
        assertSame(view.pages, focusOwner())
        fx { list(view).requestFocus() }
        // Up showed row 13, at the top or the bottom of the list depending on the layout passes in between: bring 14 in.
        fx { list(view).scrollTo(14) }
        val clicked = checkNotNull(thumbnail(view, 14))
        fx { Event.fireEvent(clicked, click()) }
        assertEquals(14, fx { view.currentPage.get() })
        assertEquals(14, fx { list(view).selectionModel.selectedIndex })
        assertSame(view.pages, focusOwner())
    }

    @Test
    fun `a picked thumbnail stays selected until the user scrolls or the pages move away, also below the top`() {
        val view = open(PanelPdfs.sideNoOutline)
        awaitRendered(view, 0)
        // Several pages in the viewport: the last ones cannot scroll to its top, so the current page is an earlier one.
        fx { repeat(4) { view.pageColumn.zoomOut() } }
        fx { toggle(view).isSelected = true }
        paint()
        val last = PanelPdfs.SIDE_PAGES - 1
        fx { list(view).scrollTo(last) }
        val clicked = checkNotNull(thumbnail(view, last))
        fx { Event.fireEvent(clicked, click()) }
        val current = fx { view.currentPage.get() }
        assertTrue(current < last, "current page $current")
        assertEquals(last, fx { list(view).selectionModel.selectedIndex })
        fx {
            val slot = view.pageColumn.pageSlots.getValue(current)
            val centre = slot.localToScene(slot.layoutBounds)
            Event.fireEvent(slot, wheel(centre.centerX, centre.centerY, 10.0))
        }
        assertEquals(fx { view.currentPage.get() }, fx { list(view).selectionModel.selectedIndex })
        // Picked again, then the pages move by another way than the user's scroll (the page field, a link, a hit).
        fx { list(view).scrollTo(last) }
        val clickedLast = checkNotNull(thumbnail(view, last))
        fx { Event.fireEvent(clickedLast, click()) }
        assertEquals(last, fx { list(view).selectionModel.selectedIndex })
        fx { view.scrollTo(PageTarget(2)) }
        val moved = fx { view.currentPage.get() }
        assertTrue(moved < current, "current page $moved")
        assertEquals(moved, fx { list(view).selectionModel.selectedIndex })
    }

    @Test
    fun `thumbnails opened after the pages moved show the current page`() {
        val view = open(PanelPdfs.sideNoOutline)
        awaitRendered(view, 0)
        fx { view.scrollTo(PageTarget(15)) }
        fx { toggle(view).isSelected = true }
        await { thumbnail(view, 15) != null }
        assertEquals(15, fx { list(view).selectionModel.selectedIndex })
        fx { view.scrollTo(PageTarget(0)) }
        assertNotNull(thumbnail(view, 0), "the list did not scroll to the first page")
        // Without a selection (a Shortcut+click took it), the list stays where it is when shown again.
        fx { view.scrollTo(PageTarget(15)) }
        assertNotNull(thumbnail(view, 15))
        fx { list(view).selectionModel.clearSelection() }
        fx { toggle(view).isSelected = false }
        fx { toggle(view).isSelected = true }
        paint()
        assertNotNull(thumbnail(view, 15), "the list scrolled away")
    }

    @Test
    fun `only a single primary click on a page jumps, not another button, a double click or empty space`() {
        val view = open(TestPdfs.text)
        awaitRendered(view, 0)
        fx {
            view.pageColumn.actualSize()
            view.scrollTo(PageTarget(0, 300.0))
        }
        val top = fx { view.pageColumn.viewTop }
        assertTrue(top > 0)
        fx { toggle(view).isSelected = true }
        paint()
        val page = checkNotNull(thumbnail(view, 0))
        fx { Event.fireEvent(page, click(MouseButton.SECONDARY)) }
        fx { Event.fireEvent(page, click(count = 2)) }
        val empty =
            fx {
                list(view).lookupAll(".list-cell").first { (it as ListCell<*>).isEmpty && it.isVisible }
            }
        fx { Event.fireEvent(empty, click()) }
        fx { Event.fireEvent(list(view), click()) }
        assertEquals(top, fx { view.pageColumn.viewTop })
        // A click on the number inside a page's cell is one on the page.
        fx { Event.fireEvent(page.lookup(".pdf-thumbnail-number"), click()) }
        assertTrue(fx { view.pageColumn.viewTop } < top)
    }

    @Test
    fun `a thumbnail has the shape of its own page`() {
        val view = open(PanelPdfs.sidePortraitLandscape)
        awaitRendered(view, 0)
        fx { toggle(view).isSelected = true }
        paint()
        val paper = fx { checkNotNull(thumbnail(view, 1)).lookup(".pdf-thumbnail-page") as Region }
        assertTrue(fx { paper.width > paper.height }, fx { "${paper.width} by ${paper.height}" })
    }

    @Test
    fun `a shorter document after a reload leaves the cells below its pages empty`() {
        val file = dir.resolve("shrinking.pdf")
        Files.copy(PanelPdfs.sideNoOutline, file)
        var reloads = 0
        val view = open(file) { opening -> opening.onReload += { reloads++ } }
        awaitRendered(view, 0)
        fx { toggle(view).isSelected = true }
        await { thumbnail(view, 1)?.let(::imageOf) != null }
        replace(file, TestPdfs.text)
        fx { view.reload() }
        await { reloads == 1 }
        paint()
        val cells = fx { list(view).lookupAll(".list-cell").map { it as ListCell<*> }.filter { it.isVisible } }
        assertTrue(cells.count { it.isEmpty } > 0)
        assertEquals(listOf(null), fx { cells.filter { it.isEmpty }.map { it.graphic }.distinct() })
    }

    @Test
    fun `a reload drops the thumbnails and renders the shown ones again, keeping the tab and the open panel`() {
        val file = dir.resolve("pages.pdf")
        Files.copy(PanelPdfs.sideNoOutline, file)
        var reloads = 0
        var cell: ListCell<Int>? = null
        // Right after the panel's own reload callback (it registered first), before any layout: the image it showed
        // and the renders it queued.
        var atReload: Pair<Image?, Int>? = null
        val view =
            open(file) { opening ->
                opening.onReload += {
                    reloads++
                    atReload = imageOnFx(checkNotNull(cell)) to queuedThumbnailsOnFx(opening)
                }
            }
        awaitRendered(view, 0)
        fx { toggle(view).isSelected = true }
        assertTrue(fx { view.split.leftShown.get() })
        await { thumbnail(view, 0)?.let(::imageOf) != null }
        cell = checkNotNull(thumbnail(view, 0))
        val before = imageOf(checkNotNull(cell))
        assertNotNull(before)
        // The same document again: its info is equal, only the reload tells the panel.
        replace(file, PanelPdfs.sideNoOutline)
        fx { view.reload() }
        await { reloads == 1 }
        val (image, queued) = checkNotNull(atReload)
        assertNull(image)
        assertTrue(queued > 0, "no thumbnail render queued at the reload")
        await { thumbnail(view, 0)?.let(::imageOf).let { it != null && it !== before } }
        assertTrue(fx { view.split.leftShown.get() })
        assertEquals("Thumbnails", selectedTab(view))
    }

    @Test
    fun `thumbnails render only while their tab shows in the panel, and dispose drops the queued ones`() {
        val executor = NamedThreads.single("test-side-render")
        val view = open(PanelPdfs.sideOutline, executor)
        awaitRendered(view, 0)
        val release = CountDownLatch(1)
        try {
            executor.execute { release.await() }
            // Page renders wait behind the thumbnails' in the same queue.
            fx { view.scrollTo(PageTarget(5)) }
            paint()
            assertEquals(0, queuedThumbnails(view))
            fx { tabs(view).selectionModel.select(1) }
            paint()
            assertTrue(queuedThumbnails(view) > 0)
            // Scrolled away, the list drops its stale renders, and only those: hiding the panel would resize the pages,
            // which queue their renders anew anyway.
            val pageRenders = queuedPageRenders(view)
            assertTrue(pageRenders > 0)
            val shown = fx { thumbnailsShown(view) }
            fx { list(view).scrollTo(0) }
            paint()
            assertTrue(fx { thumbnailsShown(view) } != shown, "the list did not scroll")
            assertEquals(pageRenders, queuedPageRenders(view))
            fx { toggle(view).isSelected = false }
            assertEquals(0, queuedThumbnails(view))
            fx { toggle(view).isSelected = true }
            paint()
            assertTrue(queuedThumbnails(view) > 0)
            fx { view.dispose() }
            assertEquals(0, queuedThumbnails(view))
        } finally {
            release.countDown()
        }
    }
}
