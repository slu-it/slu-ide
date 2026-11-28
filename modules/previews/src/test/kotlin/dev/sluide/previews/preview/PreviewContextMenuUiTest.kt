package dev.sluide.previews.preview

import dev.sluide.fileviewers.CodeEditorExtensions
import dev.sluide.fileviewers.FileViewHost
import dev.sluide.fileviewers.WindowServices
import dev.sluide.previews.json.JsonFileViewer
import dev.sluide.previews.yaml.YamlFileViewer
import javafx.concurrent.Worker
import javafx.geometry.Point2D
import javafx.scene.Scene
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Right-clicking a node of a fold-tree preview (JSON stands for them): the menu of the source editor's preview items,
 * asked with the offset in the text that the nearest node element carries (`data-offset`). The click is a
 * `contextmenu` event dispatched through the page: a real right-click into a WebView is synthetic OS input, and what
 * the test needs is the page's listener and the bridge, which see the same event.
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
                    editor.addPreviewMenuItems { offset ->
                        asked += offset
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

    /** What a dispatched `contextmenu` reports: whether the page left it unprevented, and the client point it used. */
    private class Click(
        val notPrevented: Boolean,
        val x: Double,
        val y: Double,
    )

    /** Dispatches a `contextmenu` event at the centre of the element [selector] matches (the page's `html` for null). */
    private fun PreviewFileView.rightClick(selector: String?): Click {
        val result =
            script(
                """
                (function () {
                  var el = ${selector?.let { "document.querySelector('$it')" } ?: "document.documentElement"};
                  var r = el.getBoundingClientRect();
                  var x = ${if (selector == null) "1" else "r.left + r.width / 2"};
                  var y = ${if (selector == null) "1" else "r.top + r.height / 2"};
                  var ok = el.dispatchEvent(
                    new MouseEvent('contextmenu', {bubbles: true, cancelable: true, clientX: x, clientY: y}));
                  return ok + ',' + x + ',' + y;
                })()
                """.trimIndent(),
            ) as String
        WaitForAsyncUtils.waitForFxEvents()
        val (ok, x, y) = result.split(',')
        return Click(ok.toBoolean(), x.toDouble(), y.toDouble())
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

        assertEquals(listOf("Item for $offset"), menu().items.map { it.text })
        assertEquals(listOf(offset), asked.toList())
        assertFalse(click.notPrevented, "the page's own menu is prevented")
    }

    @Test
    fun `right-clicking inside a row asks for the offset of the nearest node`(robot: FxRobot) {
        val page = show(robot)
        val row = page.offsetOf(".fold-tree div[data-offset] .number")

        // The number's own span has no data-offset: the row around it does.
        page.rightClick(".fold-tree div[data-offset] .number")

        assertEquals(listOf("Item for $row"), menu().items.map { it.text })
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
    fun `in YAML the item that is a mapping asks for its first key's offset, not the dash's`(robot: FxRobot) {
        val yaml = "- name: app\n  image: x\n"
        val page = show(robot, yaml, "data.yaml")

        page.rightClick("details[data-offset] > summary")

        assertEquals(listOf(yaml.indexOf("name")), asked.toList())
    }

    @Test
    fun `no items shows no menu, though the provider was asked`(robot: FxRobot) {
        answer = { emptyList() }
        val page = show(robot)

        page.rightClick(".fold-tree div[data-offset]")

        assertEquals(1, asked.size)
        assertEquals(emptyList(), menusShowing())
    }

    @Test
    fun `the menu opens at the click point, scaled by the page zoom`(robot: FxRobot) {
        val page = show(robot)
        robot.interact { page.webView.zoom = 2.0 }

        val click = page.rightClick(".fold-tree div[data-offset]")

        val menu = menu()
        val expected =
            assertNotNull(
                WaitForAsyncUtils.asyncFx<Point2D?> { page.webView.localToScreen(click.x * 2, click.y * 2) }.get(),
            )
        assertEquals(expected.x, menu.anchorX, 0.5)
        assertEquals(expected.y, menu.anchorY, 0.5)
    }

    @Test
    fun `a click on a node without items closes the menu of the click before`(robot: FxRobot) {
        val page = show(robot)
        val first = pretty.indexOf("\"a\"")
        answer = { offset -> if (offset == first) listOf(MenuItem("Item")) else emptyList() }
        page.rightClick("div[data-offset=\"$first\"]")
        menu()

        page.rightClick(".fold-tree div[data-offset]:not([data-offset=\"$first\"])")

        assertEquals(emptyList(), menusShowing())
    }

    @Test
    fun `right-clicking where no node is shows no menu and asks nobody`(robot: FxRobot) {
        val page = show(robot)

        val click = page.rightClick(null)

        // Documents the spec: this passes without the listener too, so it cannot catch a missing guard. The absence of
        // a menu has no signal to wait for; rightClick returned after the page's event and the FX queue were done.
        assertTrue(click.notPrevented, "the page keeps its default")
        assertTrue(asked.isEmpty())
        assertEquals(emptyList(), menusShowing())
    }
}
