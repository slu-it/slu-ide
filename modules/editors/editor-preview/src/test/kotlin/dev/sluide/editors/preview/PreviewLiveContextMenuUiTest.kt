package dev.sluide.editors.preview

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import javafx.concurrent.Worker
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.control.CheckMenuItem
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.input.ContextMenuEvent
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.stage.Window
import org.jsoup.nodes.Element
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The Live Preview item in the context menu of the preview page (ADR 0209): a check item on the view's switch, for
 * previews that follow the editor's text, below the items of the source's extensions.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewLiveContextMenuUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun hideMenus() {
        WaitForAsyncUtils.asyncFx { showingMenus().forEach { it.hide() } }.get()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    /** A preview whose page has one node with a source offset (`data-offset`), which the page's menu asks about. */
    private class OffsetPreview(
        override val liveUpdate: LiveUpdate?,
    ) : Preview {
        override fun load(
            engine: javafx.scene.web.WebEngine,
            file: Path,
            text: String,
            dark: Boolean,
            root: Path,
        ) {
            val body = Element("body")
            // Narrow, so that a pointer scaled wrongly by the page zoom misses it.
            body
                .appendElement("p")
                .attr("data-offset", "3")
                .attr("style", "width: 20px")
                .text("x")
            engine.loadPage(PreviewPage.render(body, dark))
        }
    }

    private fun show(
        robot: FxRobot,
        preview: Preview,
        extensions: CodeEditorExtensions? = null,
    ): PreviewFileView {
        val file = dir.resolve("a.prv").apply { writeText("abcdef") }
        val view = fx { PreviewFileView(file, CoreHighlighters.json, preview) }
        robot.interact {
            if (extensions != null) view.host = host(extensions)
            container.children.setAll(view.node)
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }
        }
        WaitForAsyncUtils.waitForFxEvents()
        return view
    }

    private fun host(extensions: CodeEditorExtensions) =
        object : FileViewHost {
            private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    /** Fires the JavaFX event of a right-click at the middle of the page's first node. */
    private fun rightClick(view: PreviewFileView) {
        val centre =
            fx {
                val r =
                    view.webView.engine.executeScript(
                        "(function () { var r = document.querySelector('p').getBoundingClientRect();" +
                            " return (r.left + 2) + ',' + (r.top + r.height / 2); })()",
                    ) as String
                r.split(',').map { it.toDouble() }
            }
        fx {
            val local = javafx.geometry.Point2D(centre[0] * view.webView.zoom, centre[1] * view.webView.zoom)
            val screen = checkNotNull(view.webView.localToScreen(local))
            Event.fireEvent(
                view.webView,
                ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    local.x,
                    local.y,
                    screen.x,
                    screen.y,
                    false,
                    null,
                ),
            )
        }
    }

    private fun showingMenus() = Window.getWindows().filterIsInstance<ContextMenu>().filter { it.isShowing }

    private fun menu(): ContextMenu {
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) { fx { showingMenus().isNotEmpty() } }
        return fx { showingMenus().single() }
    }

    @Test
    fun `a live preview's menu has a Live Preview check item on the view's switch`(robot: FxRobot) {
        val view = show(robot, OffsetPreview(LiveUpdate.LOAD))

        rightClick(view)

        val item = fx { menu().items.single() }
        assertIs<CheckMenuItem>(item)
        assertEquals("Live Preview", item.text)
        assertFalse(fx { item.isSelected }, "the view's own switch is off without a window")
        // The popup's ContextMenuContent toggles a CheckMenuItem on a click before it fires it; fire() alone does not
        // select it (checked: with item.fire() here this test failed at the liveEnabled assertion below).
        robot.interact { item.isSelected = true }
        assertTrue(fx { view.liveEnabled.get() })
        robot.interact { view.liveEnabled.set(false) }
        assertFalse(fx { item.isSelected }, "follows the switch")
    }

    @Test
    fun `the Live Preview item follows the extensions' items after a separator`(robot: FxRobot) {
        val extensions =
            CodeEditorExtensions().apply {
                add { editor ->
                    editor.addPreviewMenuItems { offset, _ -> listOf(MenuItem("Item for $offset")) }
                    null
                }
            }
        val view = show(robot, OffsetPreview(LiveUpdate.LOAD), extensions)

        rightClick(view)

        val items = fx { menu().items.toList() }
        assertEquals(3, items.size)
        assertEquals("Item for 3", items[0].text)
        assertIs<SeparatorMenuItem>(items[1])
        assertEquals("Live Preview", items[2].text)
    }

    @Test
    fun `a save-only preview's menu has no Live Preview item`(robot: FxRobot) {
        val extensions =
            CodeEditorExtensions().apply {
                add { editor ->
                    editor.addPreviewMenuItems { offset, _ -> listOf(MenuItem("Item for $offset")) }
                    null
                }
            }
        val view = show(robot, OffsetPreview(null), extensions)

        rightClick(view)

        assertEquals(listOf("Item for 3"), fx { menu().items.map { it.text } })
    }

    @Test
    fun `a live preview's menu also shows where the page has no node with an offset`(robot: FxRobot) {
        val view = show(robot, OffsetPreview(LiveUpdate.LOAD))
        fx { view.webView.engine.executeScript("document.querySelector('p').removeAttribute('data-offset')") }

        rightClick(view)

        assertEquals(listOf("Live Preview"), fx { menu().items.map { it.text } })
    }

    @Test
    fun `a save-only preview has no menu where the page has no node with an offset`(robot: FxRobot) {
        val view = show(robot, OffsetPreview(null))
        fx { view.webView.engine.executeScript("document.querySelector('p').removeAttribute('data-offset')") }

        val reached = CopyOnWriteArrayList<ContextMenuEvent>()
        fx { container.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED) { reached += it } }

        rightClick(view)

        // Nothing to wait for: the event is delivered synchronously, and a menu would show within it.
        assertTrue(fx { showingMenus().isEmpty() })
        assertEquals(1, reached.size, "the request is not consumed, so it reaches the parent")
    }

    @Test
    fun `at a page zoom the node under the pointer is still found`(robot: FxRobot) {
        val extensions =
            CodeEditorExtensions().apply {
                add { editor ->
                    editor.addPreviewMenuItems { offset, _ -> listOf(MenuItem("Item for $offset")) }
                    null
                }
            }
        val view = show(robot, OffsetPreview(LiveUpdate.LOAD), extensions)
        robot.interact { view.webView.zoom = 2.0 }

        rightClick(view)

        assertEquals("Item for 3", fx { menu().items.first().text })
    }

    @Test
    fun `a save-only preview whose source has no items for a node shows no menu and takes the request`(robot: FxRobot) {
        val view = show(robot, OffsetPreview(null))
        val reached = CopyOnWriteArrayList<ContextMenuEvent>()
        fx { container.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED) { reached += it } }

        rightClick(view)

        assertTrue(fx { showingMenus().isEmpty() }, "no items, no menu")
        assertEquals(emptyList(), reached.toList(), "the node was found, so the request is consumed")
    }
}
