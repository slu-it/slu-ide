package dev.sluide.ebooks.view

import dev.sluide.editors.core.ToolbarGroup
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.ToggleButton
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.Callable
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The ebook toolbar's feature groups and its progress label in a scene (ADR 0207). Needs a display. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class EbookToolbarUiTest {
    private lateinit var bar: EbookToolbar
    private lateinit var zoom: Region
    private lateinit var compactZoom: Region
    private lateinit var readAloud: ToolbarGroup
    private lateinit var search: ToggleButton

    @Start
    fun start(stage: Stage) {
        zoom = Region()
        compactZoom = Region()
        bar = EbookToolbar(zoom, compactZoom)
        readAloud = ToolbarGroup(listOf(Button("Play")))
        search = ToggleButton("Search")
        bar.showReadAloud(readAloud)
        bar.addSearchToggle(search)
        stage.scene = Scene(StackPane(bar.node), 900.0, 100.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get()

    private fun Node.inside(group: Node) = generateSequence(this) { it.parent }.any { it === group }

    @Test
    fun `the groups are Contents, the chapter buttons, Read Aloud, then progress, Book Style, zoom and Search`() {
        fx {
            val leading = bar.node.leading
            assertEquals(listOf(true, true, true), leading.map { it is ToolbarGroup })
            assertEquals(listOf(true, true, true, true), bar.node.trailing.map { it is ToolbarGroup })
            assertTrue(bar.contents.inside(leading[0]))
            assertEquals(listOf(true, true), listOf(bar.previous, bar.next).map { it.inside(leading[1]) })
            assertSame(readAloud, leading[2])
            val trailing = bar.node.trailing
            assertTrue(bar.progress.inside(trailing[0]))
            assertTrue(bar.bookStyle.inside(trailing[1]))
            assertTrue(zoom.inside(trailing[2]))
            assertTrue(compactZoom.inside(trailing[2]), "the zoom group has the compact form")
            assertEquals(ToolbarGroup.Rank.ZOOM, (trailing[2] as ToolbarGroup).compactRank)
            assertTrue(search.inside(trailing[3]))
        }
    }

    @Test
    fun `a progress text of any length leaves the toolbar's width and shows in full in a tooltip`() {
        fx {
            bar.progress.text = "One · 3 %"
            val width = bar.node.prefWidth(-1.0)
            val long = "A chapter with a title far longer than any regular one in a book · 100 %"
            bar.progress.text = long
            assertEquals(width, bar.node.prefWidth(-1.0))
            assertEquals(long, bar.progress.tooltip.text)
            assertEquals(0.0, bar.progress.minWidth)
        }
    }

    @Test
    fun `the progress label is as wide as its widest text in its font with padding, and follows both`() {
        fx {
            assertTrue("ebook-progress" in bar.progress.styleClass)

            fun widest() =
                ceil(
                    javafx.scene.text
                        .Text("A chapter title of this length · 100 %")
                        .apply {
                            font = bar.progress.font
                        }.layoutBounds.width,
                )
            bar.progress.padding = javafx.geometry.Insets(0.0, 20.0, 0.0, 10.0)
            assertEquals(widest() + 31, bar.progress.prefWidth)
            bar.progress.font =
                javafx.scene.text.Font
                    .font(30.0)
            assertEquals(widest() + 31, bar.progress.prefWidth)
        }
    }

    @Test
    fun `the progress has a tooltip only while it has a text, the same one for every text`() {
        fx {
            bar.progress.text = ""
            kotlin.test.assertNull(bar.progress.tooltip)
            bar.progress.text = "one"
            val tip = kotlin.test.assertNotNull(bar.progress.tooltip)
            bar.progress.text = "two"
            assertSame(tip, bar.progress.tooltip)
            bar.progress.text = null
            kotlin.test.assertNull(bar.progress.tooltip)
            bar.progress.text = "two"
            bar.progress.text = ""
            kotlin.test.assertNull(bar.progress.tooltip)
        }
    }

    @Test
    fun `showing Read Aloud again replaces the earlier group`() {
        fx {
            val second = ToolbarGroup(listOf(Button("Again")))
            bar.showReadAloud(second)
            assertEquals(3, bar.node.leading.size)
            assertSame(second, bar.node.leading.last())
        }
    }

    @Test
    fun `Read Aloud controls that are no group get one`() {
        fx {
            val label = javafx.scene.control.Label("controls")
            bar.showReadAloud(label)
            val group = bar.node.leading.last()
            assertTrue(group is ToolbarGroup && label.inside(group))
            assertEquals(3, bar.node.leading.size)
        }
    }
}
