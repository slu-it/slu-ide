package dev.sluide.editors.preview

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WindowServices
import javafx.event.Event
import javafx.geometry.Point2D
import javafx.scene.Scene
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.input.ContextMenuEvent
import javafx.scene.layout.StackPane
import javafx.scene.web.WebEngine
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * What the view does with the page of an unsaved edit that live preview caught up with (ADR 0197, 0209): it tells the
 * source's preview menu providers whether the page is current, and its export writes the text the page shows. Needs a
 * display: the right-click is a `ContextMenuEvent` at the WebView and the page is a WebView's.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewMenuCurrentUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    /** The fake live preview, its pages marked with a `data-offset` the menu asks for; its Export records the text. */
    private class OffsetPreview(
        private val fake: FakeLivePreview,
    ) : Preview by fake {
        /** The texts the export was asked to write. */
        val written = CopyOnWriteArrayList<String>()

        override val exports: List<FileExport> =
            listOf(
                object : FileExport {
                    override val label = "Recording"

                    override fun target(file: Path): Path = file.resolveSibling("${file.fileName}.rec")

                    override fun write(
                        file: Path,
                        text: String,
                        target: Path,
                    ): List<String> {
                        written += text
                        return emptyList()
                    }
                },
            )

        private fun marked(page: BuiltPage) =
            BuiltPage(page.html.replace("<pre ", "<pre data-offset=\"0\" "), page.frame, page.body, page.problem)

        override fun load(
            engine: WebEngine,
            file: Path,
            text: String,
            dark: Boolean,
            root: Path,
        ) {
            engine.loadPage(marked(fake.build(text, file, dark, root, null)).html)
        }

        override fun build(
            text: String,
            file: Path,
            dark: Boolean,
            root: Path,
            state: Any?,
        ): BuiltPage = marked(fake.build(text, file, dark, root, state))
    }

    private val fake = FakeLivePreview()
    private val preview = OffsetPreview(fake)
    private val release = CountDownLatch(1)

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun cleanUp() {
        release.countDown()
        fx { Window.getWindows().filterIsInstance<ContextMenu>().forEach { it.hide() } }
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun open(
        robot: FxRobot,
        extensions: CodeEditorExtensions = CodeEditorExtensions(),
    ): PreviewFileView {
        val file = dir.resolve("a.prv").apply { writeText("zero") }
        val view = fx { PreviewFileView(file, CoreHighlighters.json, preview) }
        robot.interact {
            view.host = host(extensions)
            container.children.setAll(view.node)
            view.liveEnabled.set(true)
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { shows(view, "zero") } }
        return view
    }

    /** Whether the page shows [text] (the `<pre>`'s title holds it whole) and has its node. */
    private fun shows(
        view: PreviewFileView,
        text: String,
    ): Boolean =
        script(view, "(function () { var e = document.getElementById('text'); return e ? e.title : ''; })()") == text &&
            centre(view).isNotEmpty()

    @Test
    fun `the providers are told the page is behind an edit, then current once the live page caught up`(robot: FxRobot) {
        val currents = CopyOnWriteArrayList<Boolean>()
        val extensions =
            CodeEditorExtensions().apply {
                add { editor ->
                    editor.addPreviewMenuItems { _, current ->
                        currents += current
                        listOf(MenuItem("item"))
                    }
                    null
                }
            }
        val view = open(robot, extensions)
        // Held, the build of the edit leaves the page on "zero": the editor is dirty and the page not current.
        fake.beforeBuild = { release.await() }
        robot.interact { view.source.replaceText("one") }
        assertTrue(fx { view.source.dirty.value }, "the editor is unsaved")
        fx { rightClickAtCentre(view) }

        release.countDown()
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { shows(view, "one") } }
        assertTrue(fx { view.source.dirty.value }, "still unsaved")
        fx { rightClickAtCentre(view) }

        assertEquals(listOf(false, true), currents.toList())
        val shown = fx { Window.getWindows().filterIsInstance<ContextMenu>().filter { it.isShowing } }
        // The fake is a live preview: its Live Preview item follows the provider's items below a separator.
        assertEquals(
            listOf("item", null, "Live Preview"),
            shown.single().items.map { it.text },
            "the provider's items are shown",
        )
    }

    @Test
    fun `an export writes the text the live page shows, not the saved file's`(robot: FxRobot) {
        val view = open(robot)
        robot.interact { view.source.replaceText("one") }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { shows(view, "one") } }

        robot.interact { view.export!!.export(preview.exports.single()) }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { preview.written.isNotEmpty() }
        assertEquals(listOf("one"), preview.written.toList())
        assertEquals("zero", dir.resolve("a.prv").readText(), "the file is still the saved one")
    }

    private fun script(
        view: PreviewFileView,
        code: String,
    ): Any? = view.webView.engine.executeScript(code)

    /** The centre of the page's `<pre>` in CSS pixels, as "x,y"; empty while the page has no node. */
    private fun centre(view: PreviewFileView): String =
        script(
            view,
            "(function () { var e = document.getElementById('text');" +
                " if (!e || !e.hasAttribute('data-offset')) return '';" +
                " var r = e.getBoundingClientRect(); return (r.left + r.width / 2) + ',' + (r.top + r.height / 2); })()",
        ) as String

    private fun rightClickAtCentre(view: PreviewFileView) {
        val (x, y) = centre(view).split(',').map { it.toDouble() }
        val local = Point2D(x * view.webView.zoom, y * view.webView.zoom)
        val screen = assertNotNull(view.webView.localToScreen(local))
        val event =
            ContextMenuEvent(
                ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                local.x,
                local.y,
                screen.x,
                screen.y,
                false,
                null,
            )
        Event.fireEvent(view.webView, event)
    }

    private fun host(extensions: CodeEditorExtensions) =
        object : FileViewHost {
            private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }
}
