package dev.sluide.pdf.view.side

import dev.sluide.pdf.PanelPdfs
import dev.sluide.pdf.TestPdfs
import dev.sluide.pdf.engine.OutlineItem
import dev.sluide.pdf.engine.PageTarget
import dev.sluide.pdf.view.keyPress
import dev.sluide.pdf.view.wheel
import javafx.event.Event
import javafx.scene.control.TabPane
import javafx.scene.control.TreeCell
import javafx.scene.control.skin.VirtualFlow
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseButton
import javafx.scene.text.Text
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The side panel of the PDF view and its Outline tab: what needs a scene (the panel's controls, painting, the focus, the hooks of the view
 * it follows and jumps through). Which item follows a page is [OutlineFollowTest]'s, the thumbnails' book-keeping
 * [ThumbnailCacheTest]'s.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class PdfSidePanelUiTest : PdfSidePanelUiFixture() {
    @Start
    fun start(stage: Stage) = startStage(stage)

    @Test
    fun `a PDF with an outline opens the panel on Outline, its items expanded as the PDF marks them`() {
        val view = open(PanelPdfs.sideOutline)
        awaitRendered(view, 0)
        assertTrue(fx { view.split.leftShown.get() })
        val toggle = toggle(view)
        assertTrue(fx { toggle.isSelected })
        assertEquals("Side Panel", fx { toggle.tooltip?.text })
        assertFalse(fx { toggle.isFocusTraversable })
        assertEquals("Outline", selectedTab(view))
        assertEquals(listOf("Outline", "Thumbnails"), fx { tabs(view).tabs.map { it.text } })
        assertEquals(TabPane.TabClosingPolicy.UNAVAILABLE, fx { tabs(view).tabClosingPolicy })
        val roots = fx { tree(view).root.children.toList() }
        assertEquals(listOf("1 Intro", "2 Body", "3 No destination", "4 Late", "5 End"), titles(roots))
        assertEquals(listOf(true, false, false, true, false), fx { roots.map { it.isExpanded } })
        assertEquals(listOf("1.1 Start", "1.2 More"), titles(fx { roots[0].children.toList() }))
        assertFalse(fx { tree(view).isShowRoot })
        // Page 1 is the current page: its last item in document order, a child on its parent's page.
        assertEquals("1.1 Start", selectedTitle(view))
        assertFalse(
            fx {
                tabs(view)
                    .tabs[0]
                    .content
                    .lookup(".pdf-outline-placeholder")
                    .isVisible
            },
        )
    }

    @Test
    fun `a click on an item scrolls to its page and gives the focus to the pages`() {
        val view = open(PanelPdfs.sideOutline)
        awaitRendered(view, 0)
        fx { tree(view).requestFocus() }
        fx { Event.fireEvent(cell(view, "1.2 More"), click()) }
        assertEquals(1, fx { view.currentPage.get() })
        assertEquals("1.2 More", selectedTitle(view))
        assertSame(view.pages, focusOwner())
    }

    @Test
    fun `Enter on the selected item jumps, the arrow keys only move the selection`() {
        val view = open(PanelPdfs.sideOutline)
        awaitRendered(view, 0)
        assertEquals(5, fx { tree(view).root.children.size })
        fx {
            val tree = tree(view)
            tree.requestFocus()
            tree.selectionModel.select(tree.root.children[3])
            Event.fireEvent(tree, keyPress(KeyCode.DOWN))
        }
        assertEquals("4.1 Deep", selectedTitle(view))
        assertEquals(0, fx { view.currentPage.get() })
        assertSame(tree(view), focusOwner())
        fx { Event.fireEvent(tree(view), keyPress(KeyCode.ENTER)) }
        assertEquals(5, fx { view.currentPage.get() })
        assertSame(view.pages, focusOwner())
    }

    @Test
    fun `scrolling the pages moves the selection to the item of the current page, never into a collapsed one`() {
        val view = open(PanelPdfs.sideOutline)
        awaitRendered(view, 0)
        wheelTo(view, 1)
        assertEquals("1.2 More", selectedTitle(view))
        // Page 4 (0-based 3) is "2.1 Hidden"'s, under the collapsed "2 Body".
        wheelTo(view, 3)
        assertEquals(3, fx { view.currentPage.get() })
        assertEquals("2 Body", selectedTitle(view))
        assertFalse(fx { tree(view).root.children[1].isExpanded })
    }

    @Test
    fun `a jump keeps the picked item selected until the user scrolls or the pages move away from its page`() {
        val view = open(PanelPdfs.sideOutline)
        awaitRendered(view, 0)
        fx { view.scrollTo(PageTarget(4)) }
        assertEquals("4 Late", selectedTitle(view))
        // Following would pick "1.1 Start", the last item of page 1.
        fx { Event.fireEvent(cell(view, "1 Intro"), click()) }
        assertEquals(0, fx { view.currentPage.get() })
        assertEquals("1 Intro", selectedTitle(view))
        fx {
            val slot = view.pageColumn.pageSlots.getValue(0)
            val centre = slot.localToScene(slot.layoutBounds)
            Event.fireEvent(slot, wheel(centre.centerX, centre.centerY, -10.0))
        }
        assertEquals(0, fx { view.currentPage.get() })
        assertEquals("1.1 Start", selectedTitle(view))
        // Picked again, then the pages move by another way than the user's scroll (the page field, a link, a hit).
        fx { Event.fireEvent(cell(view, "1 Intro"), click()) }
        assertEquals("1 Intro", selectedTitle(view))
        fx { view.scrollTo(PageTarget(6)) }
        assertEquals("5 End", selectedTitle(view))
    }

    @Test
    fun `an item without a destination is dimmed and does nothing on a click or Enter`() {
        val view = open(PanelPdfs.sideOutline)
        awaitRendered(view, 0)
        fx { view.scrollTo(PageTarget(2)) }
        val dimmed = cell(view, "3 No destination")
        assertTrue(fx { "pdf-outline-dimmed" in dimmed.styleClass })
        assertEquals(0.5, fx { dimmed.opacity }, 0.01)
        assertEquals(1.0, fx { cell(view, "2 Body").opacity })
        fx { tree(view).requestFocus() }
        fx { Event.fireEvent(dimmed, click()) }
        assertEquals("3 No destination", selectedTitle(view))
        fx { Event.fireEvent(tree(view), keyPress(KeyCode.ENTER)) }
        assertEquals(2, fx { view.currentPage.get() })
        assertSame(tree(view), focusOwner())
        // Collapsed, "1 Intro" moves the items below it up into cells that showed others.
        fx { tree(view).root.children[0].isExpanded = false }
        cell(view, "4.1 Deep")
        val dimming =
            fx {
                tree(view)
                    .lookupAll(".tree-cell")
                    .map { it as TreeCell<*> }
                    .filter { !it.isEmpty && it.isVisible }
                    .associate { (it.item as OutlineItem).title to ("pdf-outline-dimmed" in it.styleClass) }
            }
        assertEquals(mapOf("3 No destination" to true), dimming.filterValues { it })
        assertTrue("4.1 Deep" in dimming, dimming.toString())
    }

    @Test
    fun `only a single primary click on an item jumps, not another button, a double click, an arrow or empty space`() {
        val view = open(PanelPdfs.sideOutline)
        awaitRendered(view, 0)
        val more = cell(view, "1.2 More")
        fx { Event.fireEvent(more, click(MouseButton.SECONDARY)) }
        fx { Event.fireEvent(more, click(count = 2)) }
        val late = cell(view, "4 Late")
        fx { Event.fireEvent(late.lookup(".tree-disclosure-node"), click()) }
        val empty = emptyCell(view)
        fx { Event.fireEvent(empty, click()) }
        fx { Event.fireEvent(tree(view), click()) }
        assertEquals(0, fx { view.currentPage.get() })
        // A click on the title inside an item's cell is one on the item.
        fx { Event.fireEvent(more.lookup(".text"), click()) }
        assertEquals(1, fx { view.currentPage.get() })
    }

    @Test
    fun `Enter in the lists is consumed, other keys do not jump, and Enter without a selection does nothing`() {
        val view = open(PanelPdfs.sideOutline)
        awaitRendered(view, 0)
        var enters = 0
        fx { view.node.addEventHandler(KeyEvent.KEY_PRESSED) { if (it.code == KeyCode.ENTER) enters++ } }
        fx {
            val tree = tree(view)
            tree.selectionModel.select(tree.root.children[3])
            Event.fireEvent(tree, keyPress(KeyCode.X, text = "x"))
        }
        assertEquals(0, fx { view.currentPage.get() })
        fx { Event.fireEvent(tree(view), keyPress(KeyCode.ENTER)) }
        assertEquals(4, fx { view.currentPage.get() })
        fx {
            tabs(view).selectionModel.select(1)
            list(view).selectionModel.clearSelection()
            Event.fireEvent(list(view), keyPress(KeyCode.ENTER))
        }
        assertEquals(4, fx { view.currentPage.get() })
        fx {
            list(view).selectionModel.select(2)
            Event.fireEvent(list(view), keyPress(KeyCode.X, text = "x"))
        }
        assertEquals(4, fx { view.currentPage.get() })
        fx {
            list(view).selectionModel.select(0)
            Event.fireEvent(list(view), keyPress(KeyCode.ENTER))
        }
        assertEquals(0, fx { view.currentPage.get() })
        assertEquals(0, enters)
    }

    @Test
    fun `the placeholder does not show while no document is open`() {
        val view = open(TestPdfs.notPdf)
        await {
            view.pageNotice.text.text
                .startsWith("Not a valid PDF")
        }
        assertFalse(fx { placeholder(view).isVisible })
    }

    @Test
    fun `a PDF without an outline opens with the panel closed, Thumbnails selected and a placeholder on Outline`() {
        val view = open(PanelPdfs.sideNoOutline)
        awaitRendered(view, 0)
        assertFalse(fx { view.split.leftShown.get() })
        assertFalse(fx { toggle(view).isSelected })
        assertEquals("Thumbnails", selectedTab(view))
        val placeholder = placeholder(view)
        assertEquals("This PDF has no outline.", fx { placeholder.text })
        assertTrue(fx { placeholder.isVisible })
        assertFalse(fx { tree(view).isVisible })
    }

    @Test
    fun `the outline scrolls to show the item it follows, also one followed while the panel was hidden`() {
        val view = open(PanelPdfs.sideLongOutline)
        awaitRendered(view, 0)
        // Page 1 comes before the first item's.
        assertNull(selectedTitle(view))
        fx { view.scrollTo(PageTarget(50)) }
        assertEquals("Page 51", selectedTitle(view))
        cell(view, "Page 51")
        // The user scrolls the outline away and widens the panel: it stays where the user left it, it followed once.
        fx { (tree(view).lookup(".virtual-flow") as VirtualFlow<*>).scrollTo(0) }
        fx { view.split.node.setDividerPosition(0, 0.4) }
        paint()
        cell(view, "Page 2")
        val shown =
            fx {
                tree(view)
                    .lookupAll(".tree-cell")
                    .map { it as TreeCell<*> }
                    .filter { !it.isEmpty && it.isVisible }
                    .map { (it.item as OutlineItem).title }
            }
        assertFalse("Page 51" in shown, "$shown")
        fx { toggle(view).isSelected = false }
        fx { view.scrollTo(PageTarget(10)) }
        fx { toggle(view).isSelected = true }
        assertEquals("Page 11", selectedTitle(view))
        paint()
        cell(view, "Page 11")
        fx { view.scrollTo(PageTarget(0)) }
        assertNull(selectedTitle(view))
    }

    @Test
    fun `an outline followed before the panel was ever shown scrolls to its item once it shows`() {
        // Without an outline the panel starts closed; one that comes with a reload keeps it so, never laid out.
        val file = dir.resolve("outline.pdf")
        Files.copy(PanelPdfs.sideNoOutline, file)
        var reloads = 0
        val view = open(file) { opening -> opening.onReload += { reloads++ } }
        awaitRendered(view, 0)
        replace(file, PanelPdfs.sideLongOutline)
        fx { view.reload() }
        await { reloads == 1 }
        assertFalse(fx { view.split.leftShown.get() })
        fx { view.scrollTo(PageTarget(50)) }
        assertEquals("Page 51", selectedTitle(view))
        // A layout of the tree before it has its skin (as `cell` makes one) has no rows to scroll yet.
        fx { tree(view).layout() }
        fx {
            toggle(view).isSelected = true
            tabs(view).selectionModel.select(0)
        }
        paint()
        cell(view, "Page 51")
    }

    @Test
    fun `a long title shows on one line, cut off within the panel, with the whole title as tooltip`() {
        val view = open(PanelPdfs.sideLongOutline)
        awaitRendered(view, 0)
        fx { view.scrollTo(PageTarget(PanelPdfs.SIDE_LONG_PAGES - 1)) }
        assertEquals(PanelPdfs.SIDE_LONG_TITLE, selectedTitle(view), "the outline did not follow the last page")
        paint()
        val long = cell(view, PanelPdfs.SIDE_LONG_TITLE)
        assertEquals(PanelPdfs.SIDE_LONG_TITLE.replace("\n", " "), fx { long.text })
        assertEquals(PanelPdfs.SIDE_LONG_TITLE, fx { long.tooltip?.text })
        assertTrue(fx { long.width <= tree(view).width }, fx { "${long.width} in ${tree(view).width}" })
        assertTrue(
            fx { (long.lookup(".text") as Text).text.endsWith("...") },
            fx { (long.lookup(".text") as Text).text },
        )
    }

    @Test
    fun `the toggle hides the panel and shows it again at the width it had, and follows the split`() {
        val view = open(PanelPdfs.sideOutline)
        awaitRendered(view, 0)
        assertTrue(fx { view.split.leftShown.get() })
        await { view.split.left.width in 210.0..222.0 }
        fx { view.split.node.setDividerPosition(0, 0.4) }
        await { view.split.left.width > 300 }
        val dragged = fx { view.split.left.width }
        fx { toggle(view).isSelected = false }
        assertFalse(fx { view.split.leftShown.get() })
        assertFalse(
            fx {
                view.split.node.items
                    .contains(view.split.left)
            },
        )
        fx { toggle(view).isSelected = true }
        // The split sizes its panels at once and once more a pulse later, which a snapshot waits for.
        paint()
        assertEquals(dragged, fx { view.split.left.width }, 1.0)
        fx { view.split.showLeft(false) }
        assertFalse(fx { toggle(view).isSelected })
        fx { view.split.showLeft(true) }
        assertTrue(fx { toggle(view).isSelected })
    }

    @Test
    fun `a reload rebuilds the outline from the new file`() {
        val file = dir.resolve("outline.pdf")
        Files.copy(PanelPdfs.sideOutline, file)
        var reloads = 0
        val view = open(file) { opening -> opening.onReload += { reloads++ } }
        awaitRendered(view, 0)
        fx {
            view.scrollTo(PageTarget(4))
            tabs(view).selectionModel.select(1)
            toggle(view).isSelected = false
        }
        replace(file, PanelPdfs.sideOutlineRenamed)
        fx { view.reload() }
        await { reloads == 1 }
        val roots = fx { tree(view).root.children.toList() }
        assertEquals(
            listOf("New 1 Intro", "New 2 Body", "New 3 No destination", "New 4 Late", "New 5 End"),
            titles(roots),
        )
        assertEquals("New 4 Late", selectedTitle(view))
        assertEquals(4, fx { list(view).selectionModel.selectedIndex })
        // The user's choices stay: the start rule (open on Outline) is for the first document only.
        assertFalse(fx { view.split.leftShown.get() })
        assertEquals("Thumbnails", selectedTab(view))
    }
}
