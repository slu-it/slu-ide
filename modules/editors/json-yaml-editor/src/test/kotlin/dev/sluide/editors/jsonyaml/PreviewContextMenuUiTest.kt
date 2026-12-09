package dev.sluide.editors.jsonyaml

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.jsonyaml.json.JsonFileViewer
import dev.sluide.editors.jsonyaml.yaml.YamlFileViewer
import dev.sluide.editors.preview.PreviewFileView
import javafx.concurrent.Worker
import javafx.event.Event
import javafx.geometry.Point2D
import javafx.scene.Scene
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.input.ContextMenuEvent
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.stage.Window
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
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
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Right-clicking a node of a fold-tree preview (JSON stands for them): the menu of the source editor's preview items,
 * asked with the offset in the text that the node under the pointer carries (`data-offset`).
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewContextMenuUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()
    private var view: PreviewFileView? = null

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun hideMenus() {
        WaitForAsyncUtils.asyncFx { showingMenus().forEach { it.hide() } }.get()
    }

    /** The offsets the source's provider was asked for. */
    private val asked = CopyOnWriteArrayList<Int>()

    /** The `current` the provider was told with each ask. */
    private val askedCurrent = CopyOnWriteArrayList<Boolean>()

    /** What the provider answers; by default one item naming the offset. */
    private var answer: (Int) -> List<MenuItem> = { offset -> listOf(MenuItem("Item for $offset")) }

    private val pretty = "{\n  \"a\": 1,\n  \"b\": {\n    \"c\": true\n  }\n}\n"

    private fun show(
        robot: FxRobot,
        content: String = pretty,
        name: String = "data.json",
    ): PreviewFileView {
        val file = dir.resolve(name).apply { writeText(content) }
        val viewer = if (name.endsWith(".json")) JsonFileViewer() else YamlFileViewer()
        val opened = WaitForAsyncUtils.asyncFx<PreviewFileView> { viewer.open(file) as PreviewFileView }.get()
        val extensions =
            CodeEditorExtensions().apply {
                add { editor ->
                    editor.addPreviewMenuItems { offset, current ->
                        asked += offset
                        askedCurrent += current
                        answer(offset)
                    }
                    null
                }
            }
        robot.interact {
            opened.host = host(extensions)
            container.children.setAll(opened.node)
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils
                .asyncFx<Boolean> { opened.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }
                .get()
        }
        WaitForAsyncUtils.waitForFxEvents()
        view = opened
        return opened
    }

    private fun host(extensions: CodeEditorExtensions) =
        object : FileViewHost {
            private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    private fun PreviewFileView.script(code: String): Any? =
        WaitForAsyncUtils.asyncFx<Any?> { webView.engine.executeScript(code) }.get()

    /** The `data-offset` of the first element matching [selector]'s node, as the page has it. */
    private fun PreviewFileView.offsetOf(selector: String): Int =
        (script("document.querySelector('$selector').closest('[data-offset]').getAttribute('data-offset')") as String)
            .toInt()

    /** What a fired request reports: the screen point it was at. */
    private class Click(
        val screen: Point2D,
    )

    /**
     * Fires a JavaFX `ContextMenuEvent` (what the platform's popup trigger sends) at the WebView, at the centre of the
     * element [selector] matches (its left edge for [atLeft]), or at the bottom right corner of the view, below the page's nodes, for null. A real
     * right-click is OS input; the event is what it turns into, and the point comes from the page's own layout.
     */
    private fun PreviewFileView.rightClick(
        selector: String?,
        atLeft: Boolean = false,
        keyboard: Boolean = false,
    ): Click {
        val zoom = webView.zoom
        val (x, y) =
            if (selector == null) {
                WaitForAsyncUtils
                    .asyncFx<Pair<Double, Double>> {
                        (webView.width - 2) / zoom to
                            (webView.height - 2) / zoom
                    }.get()
            } else {
                val centre =
                    script(
                        "(function () { var r = document.querySelector('$selector').getBoundingClientRect();" +
                            " return (${if (atLeft) "r.left + 1" else "r.left + r.width / 2"}) + ',' + (r.top + r.height / 2); })()",
                    ) as String
                centre.split(',').let { it[0].toDouble() to it[1].toDouble() }
            }
        return WaitForAsyncUtils
            .asyncFx<Click> {
                val local = Point2D(x * zoom, y * zoom)
                val screen = assertNotNull(webView.localToScreen(local))
                val event =
                    ContextMenuEvent(
                        ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                        local.x,
                        local.y,
                        screen.x,
                        screen.y,
                        keyboard,
                        null,
                    )
                Event.fireEvent(webView, event)
                Click(screen)
            }.get()
    }

    private fun showingMenus() = Window.getWindows().filterIsInstance<ContextMenu>().filter { it.isShowing }

    private fun menu(): ContextMenu {
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { showingMenus().isNotEmpty() }.get()
        }
        return WaitForAsyncUtils.asyncFx<ContextMenu> { showingMenus().single() }.get()
    }

    private fun menusShowing() = WaitForAsyncUtils.asyncFx<List<ContextMenu>> { showingMenus() }.get()

    @Test
    fun `right-clicking a node shows the source's items for the offset of the node`(robot: FxRobot) {
        val page = show(robot)
        val offset = pretty.indexOf("\"b\"")

        val click = page.rightClick("details[data-offset=\"$offset\"] > summary")

        // The items of the source, then the Live Preview item below a separator.
        assertEquals(listOf("Item for $offset", null, "Live Preview"), menu().items.map { it.text })
        assertEquals(listOf(offset), asked.toList())
        val anchor = menu().let { it.anchorX to it.anchorY }
        assertEquals(click.screen.x to click.screen.y, anchor, "the menu is at the pointer")
    }

    @Test
    fun `right-clicking inside a row asks for the offset of the nearest node`(robot: FxRobot) {
        val page = show(robot)
        val row = page.offsetOf(".fold-tree div[data-offset] .number")

        // The number's own span has no data-offset: the row around it does.
        page.rightClick(".fold-tree div[data-offset] .number")

        assertEquals(listOf("Item for $row", null, "Live Preview"), menu().items.map { it.text })
        assertEquals(listOf(row), asked.toList())
    }

    @Test
    fun `in minified JSON the member's own offset is asked, not its line's`(robot: FxRobot) {
        val minified = "{\"a\":{\"b\":1}}"
        val page = show(robot, minified)

        page.rightClick("div[data-offset] .property")

        assertEquals(listOf(minified.indexOf("\"b\"")), asked.toList())
    }

    @Test
    fun `in YAML a right-click on the key of a compact item asks for the key's offset, on its dash for the item's`(
        robot: FxRobot,
    ) {
        val yaml = "- name: app\n  image: x\n"
        val page = show(robot, yaml, "data.yaml")

        page.rightClick("details[data-offset] > summary .property")
        page.rightClick("details[data-offset] > summary", atLeft = true)

        assertEquals(listOf(yaml.indexOf("name"), 0), asked.toList())
    }

    @Test
    fun `a request made by the keyboard shows no menu and asks nobody`(robot: FxRobot) {
        val page = show(robot)

        page.rightClick(".fold-tree div[data-offset]", keyboard = true)

        assertEquals(emptyList(), asked.toList())
        assertEquals(emptyList(), menusShowing())
    }

    @Test
    fun `no items shows the menu with only Live Preview, though the provider was asked`(robot: FxRobot) {
        answer = { emptyList() }
        val page = show(robot)

        page.rightClick(".fold-tree div[data-offset]")

        assertEquals(1, asked.size)
        assertEquals(listOf("Live Preview"), menu().items.map { it.text })
    }

    @Test
    fun `with the page zoomed the node under the pointer is asked for, and the menu opens at the pointer`(
        robot: FxRobot,
    ) {
        val page = show(robot)
        robot.interact { page.webView.zoom = 2.0 }
        val row = pretty.indexOf("\"b\"")

        val click = page.rightClick("details[data-offset=\"$row\"] > summary")

        assertEquals(listOf(row), asked.toList())
        val menu = menu()
        assertEquals(click.screen.x, menu.anchorX, 0.5)
        assertEquals(click.screen.y, menu.anchorY, 0.5)
    }

    @Test
    fun `a click on a node without items replaces the menu of the click before by that of Live Preview alone`(
        robot: FxRobot,
    ) {
        val page = show(robot)
        val first = pretty.indexOf("\"a\"")
        answer = { offset -> if (offset == first) listOf(MenuItem("Item")) else emptyList() }
        page.rightClick("div[data-offset=\"$first\"]")
        menu()

        page.rightClick(".fold-tree div[data-offset]:not([data-offset=\"$first\"])")

        assertEquals(listOf("Live Preview"), menu().items.map { it.text })
        assertEquals(1, menusShowing().size)
    }

    @Test
    fun `right-clicking where no node is shows the menu with only Live Preview and asks nobody`(robot: FxRobot) {
        val page = show(robot)

        page.rightClick(null)

        assertEquals(listOf("Live Preview"), menu().items.map { it.text })
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a live page that caught up with unsaved text asks with the offsets of that text, as current`(robot: FxRobot) {
        val page = show(robot)
        val edited = "{\"zz\": 1, \"b\": 2}"

        robot.interact {
            page.liveEnabled.set(true)
            page.source.replaceText(edited)
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            page.script("document.body.textContent.indexOf('zz') >= 0") == true
        }
        page.rightClick("div[data-offset] .property")

        assertEquals(listOf(edited.indexOf("\"zz\"")), asked.toList())
        assertEquals(listOf(true), askedCurrent.toList())
        assertEquals(listOf("Item for 1", "Live Preview"), menu().items.mapNotNull { it.text })
    }
}
