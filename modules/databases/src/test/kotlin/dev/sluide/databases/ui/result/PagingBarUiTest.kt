package dev.sluide.databases.ui.result

import dev.sluide.databases.result.PageState
import dev.sluide.editors.core.ToolbarGroup
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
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
import kotlin.test.assertTrue

/** The paging bar's feature groups and its status label in a scene (ADR 0207). Needs a display. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PagingBarUiTest {
    private lateinit var bar: PagingBar
    private lateinit var extra: Button
    private lateinit var more: Button

    @Start
    fun start(stage: Stage) {
        extra = Button("Extra")
        more = Button("More")
        bar = PagingBar(PagingActions({}, {}, {}, {}, {}, {}))
        bar.addActions(listOf(extra, more))
        stage.scene = Scene(StackPane(bar.node), 900.0, 100.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx(Callable { block() }).get()

    private fun Node.inside(group: Node) = generateSequence(this) { it.parent }.any { it === group }

    private fun tip(text: String) = bar.node.lookupAll(".result-button").first { (it as Button).tooltip.text == text }

    @Test
    fun `the groups are paging, the page size, Reload and the added actions, with the status trailing`() {
        fx {
            val leading = bar.node.leading
            assertEquals(listOf(true, true, true, true), leading.map { it is ToolbarGroup })
            assertEquals(listOf(true), bar.node.trailing.map { it is ToolbarGroup })
            val (paging, size, reload, actions) = leading
            val pagingNodes = listOf("First Page", "Previous Page", "Next Page", "Last Page").map { tip(it) }
            assertEquals(List(4) { true }, pagingNodes.map { it.inside(paging) })
            assertEquals(true, bar.node.lookup(".result-page-label").inside(paging))
            assertEquals(true, bar.pageField.inside(size))
            assertEquals(true, tip("Reload").inside(reload))
            assertEquals(listOf(true, true), listOf(extra, more).map { it.inside(actions) })
            assertEquals(true, bar.node.lookup(".result-status").inside(bar.node.trailing.single()))
        }
    }

    @Test
    fun `a status of any length leaves the toolbar's width and shows in full in a tooltip`() {
        fx {
            bar.update(null, false, "12 ms", false)
            val width = bar.node.prefWidth(-1.0)
            val long = "Export failed: " + "a very long reason ".repeat(8)
            bar.update(null, false, long, true)
            val status = bar.node.lookup(".result-status") as Label
            assertEquals(width, bar.node.prefWidth(-1.0))
            assertEquals(long, status.tooltip.text)
            assertEquals(0.0, status.minWidth)
        }
    }

    @Test
    fun `paging leaves the toolbar's width, and the widest page label is drawn whole`() {
        fun state(
            index: Int,
            rows: Int,
            capped: Boolean,
        ) = PageState(500, index, rows, !capped && rows < 500, 100000, capped)
        fx {
            val label = bar.node.lookup(".result-page-label") as Label
            bar.update(state(0, 500, false), false, "", false)
            val width = bar.node.prefWidth(-1.0)
            val widest = state(199, 500, true)
            bar.update(widest, false, "", false)
            bar.node.applyCss()
            bar.node.layout()
            assertEquals("99501–100000 of 100000+ (limit)", label.text)
            assertEquals(label.text, label.tooltip.text, "the page label shows its whole text in a tooltip")
            assertEquals(width, bar.node.prefWidth(-1.0))
            val text =
                javafx.scene.text
                    .Text(label.text)
                    .apply { font = label.font }
            assertTrue(label.width >= text.layoutBounds.width + label.insets.left + label.insets.right)
        }
    }

    @Test
    fun `the status and the page label are as wide as their widest text in their font with padding`() {
        fx {
            val status = bar.node.lookup(".result-status") as Label
            val page = bar.node.lookup(".result-page-label") as Label

            fun width(
                label: Label,
                text: String,
            ) = ceil(
                javafx.scene.text
                    .Text(text)
                    .apply { font = label.font }
                    .layoutBounds.width,
            ) + 31
            for (label in listOf(status, page)) label.padding = javafx.geometry.Insets(0.0, 20.0, 0.0, 10.0)
            assertEquals(width(status, "99.9 s, re-executed, limit reached"), status.prefWidth)
            assertEquals(width(page, "99501–100000 of 100000+ (limit)"), page.prefWidth)
            assertEquals(0.0, page.minWidth, "the page label may shrink")
            status.font =
                javafx.scene.text.Font
                    .font(30.0)
            assertEquals(width(status, "99.9 s, re-executed, limit reached"), status.prefWidth)
            assertEquals(0.0, status.minWidth)
        }
    }

    @Test
    fun `the status has a tooltip only while it has a text, the same one for every text`() {
        fx {
            val status = bar.node.lookup(".result-status") as Label
            bar.update(null, false, "", false)
            kotlin.test.assertNull(status.tooltip)
            bar.update(null, false, "one", false)
            val tip = kotlin.test.assertNotNull(status.tooltip)
            bar.update(null, false, "two", false)
            kotlin.test.assertSame(tip, status.tooltip)
            bar.update(null, false, "", false)
            kotlin.test.assertNull(status.tooltip)
        }
    }
}
