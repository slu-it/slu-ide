package dev.sluide.previews.json

import dev.sluide.fileviewers.CodeEditorExtensions
import dev.sluide.fileviewers.EditorMenuTarget
import dev.sluide.fileviewers.FileViewHost
import dev.sluide.fileviewers.WindowServices
import dev.sluide.previews.preview.PreviewFileView
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.stage.Window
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
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Right-clicking a node of a fold-tree preview (JSON stands for them): the menu of the source editor's preview items.
 * The click is a `contextmenu` event dispatched through the page: a real right-click into a WebView is synthetic OS
 * input, and what the test needs is the page's listener and the bridge, which see the same event.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewContextMenuUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private val asked = mutableListOf<EditorMenuTarget>()

    private fun show(robot: FxRobot): PreviewFileView {
        val file = dir.resolve("data.json").apply { writeText("{\n  \"a\": 1,\n  \"b\": {\n    \"c\": true\n  }\n}\n") }
        val view = WaitForAsyncUtils.asyncFx<PreviewFileView> { JsonFileViewer().open(file) as PreviewFileView }.get()
        val extensions =
            CodeEditorExtensions().apply {
                add { editor ->
                    editor.addPreviewMenuItems { target ->
                        asked += target
                        listOf(MenuItem("Item for ${target.line}"))
                    }
                    null
                }
            }
        robot.interact {
            view.host = host(extensions)
            container.children.setAll(view.node)
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }.get()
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

    private fun PreviewFileView.script(code: String): Any? =
        WaitForAsyncUtils.asyncFx<Any?> { webView.engine.executeScript(code) }.get()

    /** Dispatches a `contextmenu` event at the centre of the element [selector] matches, or at (1, 1) when null. */
    private fun PreviewFileView.rightClick(selector: String?) {
        script(
            """
            (function () {
              var el = ${selector?.let { "document.querySelector('$it')" } ?: "document.documentElement"};
              var r = el.getBoundingClientRect();
              var x = ${if (selector == null) "1" else "r.left + r.width / 2"};
              var y = ${if (selector == null) "1" else "r.top + r.height / 2"};
              el.dispatchEvent(new MouseEvent('contextmenu', {bubbles: true, cancelable: true, clientX: x, clientY: y}));
            })()
            """.trimIndent(),
        )
        WaitForAsyncUtils.waitForFxEvents()
    }

    private fun showingMenus() = Window.getWindows().filterIsInstance<ContextMenu>().filter { it.isShowing }

    @Test
    fun `right-clicking a node shows the source's preview items for its line`(robot: FxRobot) {
        val view = show(robot)

        view.rightClick("[data-line=\"3\"]")
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { showingMenus().isNotEmpty() }.get()
        }

        val menu = WaitForAsyncUtils.asyncFx<ContextMenu> { showingMenus().single() }.get()
        assertEquals(listOf("Item for 3"), menu.items.map { it.text })
        assertEquals(listOf(EditorMenuTarget(3, 0, "")), asked)
        robot.interact { menu.hide() }
    }

    @Test
    fun `right-clicking where no node is shows no menu and asks nobody`(robot: FxRobot) {
        val view = show(robot)

        view.rightClick(null)

        // Nothing to wait for: the absence of a menu has no signal, the page's event ran synchronously and the bridge
        // call is delivered by the waitForFxEvents of rightClick.
        assertTrue(WaitForAsyncUtils.asyncFx<Boolean> { showingMenus().isEmpty() }.get())
        assertFalse(asked.isNotEmpty())
    }
}
