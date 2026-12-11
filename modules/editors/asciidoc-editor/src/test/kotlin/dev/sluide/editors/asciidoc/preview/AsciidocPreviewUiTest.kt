package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.AsciidocConversions
import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions
import dev.sluide.editors.asciidoc.engine.startedEngine
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.clickAt
import dev.sluide.editors.preview.press
import dev.sluide.filewatcher.FileWatcher
import javafx.application.ColorScheme
import javafx.application.Platform
import javafx.event.Event
import javafx.scene.Scene
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.stage.Stage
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
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

/**
 * The AsciiDoc preview in a real view and web view, with the real engine (one per class, it takes seconds to start)
 * unless a test needs the start itself. Needs a display: what is painted, the page's script and the file watcher's
 * callbacks on the FX thread are WebKit's and JavaFX's.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class AsciidocPreviewUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    private val watcher = FileWatcher(Platform::runLater, 50.milliseconds)

    private val views = mutableListOf<PreviewFileView>()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 900.0, 500.0)
        stage.show()
    }

    @AfterEach
    fun close() {
        fx { views.forEach { it.dispose() } }
        watcher.close()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get(10, TimeUnit.SECONDS)

    private fun PreviewFileView.script(code: String): Any? = fx { webView.engine.executeScript(code) }

    /** Opens [text] as `doc.adoc` in a view of an AsciiDoc preview of [engine], placed in the scene. */
    private fun open(
        robot: FxRobot,
        text: String,
        engine: AsciidocConversions = shared,
    ): PreviewFileView {
        val file = dir.resolve("doc.adoc").apply { writeText(text) }
        val preview = AsciidocPreview(engine, FenceRenderers(emptyList()), { null }, watcher::watch)
        val view = fx { PreviewFileView(file, CoreHighlighters.json, preview) }
        views += view
        robot.interact { container.children.setAll(view.node) }
        return view
    }

    /** Waits until the text of the first element [query] selects in [view]'s page is [text]. */
    private fun awaitText(
        view: PreviewFileView,
        query: String,
        text: String,
        seconds: Long = 15,
    ) {
        WaitForAsyncUtils.waitFor(seconds, TimeUnit.SECONDS) {
            view.script("(document.querySelector('$query') || {}).textContent") == text
        }
        WaitForAsyncUtils.waitForFxEvents()
    }

    /**
     * Presses, releases and clicks the primary button over the middle of the [index]th link of a paragraph, as a
     * pointer does: WebKit makes the page's click of it (input on a WebView, `docs/testing.md`).
     */
    private fun PreviewFileView.clickLink(index: Int) {
        val point =
            script(
                "(function () { var r = document.querySelectorAll('.paragraph a')[$index].getBoundingClientRect();" +
                    " return (r.left + r.width / 2) + ',' + (r.top + r.height / 2); })()",
            ).toString().split(',').map { it.toDouble() }
        fx {
            val scene = webView.localToScene(point[0], point[1])
            val screen = webView.localToScreen(point[0], point[1])
            for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                val down = type == MouseEvent.MOUSE_PRESSED
                Event.fireEvent(
                    webView,
                    MouseEvent(
                        type,
                        scene.x,
                        scene.y,
                        screen.x,
                        screen.y,
                        MouseButton.PRIMARY,
                        1,
                        false,
                        false,
                        false,
                        false,
                        down,
                        false,
                        false,
                        false,
                        false,
                        true,
                        null,
                    ),
                )
            }
        }
        WaitForAsyncUtils.waitForFxEvents()
    }

    private fun PreviewFileView.style(
        query: String,
        property: String,
    ) = script("getComputedStyle(document.querySelector('$query')).getPropertyValue('$property')")

    @Test
    fun `the page looks as Asciidoctor renders it and stays light in the dark theme`(robot: FxRobot) {
        robot.interact { container.scene.preferences.colorScheme = ColorScheme.DARK }
        val view =
            open(
                robot,
                "= Guide\n\n== Usage\n\nSome text.\n\nNOTE: Mind this.\n\n" +
                    "[source,kotlin]\n----\nval x = 1\n----\n",
            )
        awaitText(view, "h2", "Usage")

        assertEquals(false, view.script("document.body.classList.contains('dark')"))
        assertEquals("rgb(255, 255, 255)", view.style("body", "background-color"))
        assertEquals("rgba(0, 0, 0, 0.8)", view.style("body", "color"))
        assertEquals("rgb(186, 57, 37)", view.style("h2", "color"), "Asciidoctor's heading colour")
        assertEquals("none", view.style("h2", "border-bottom-style"), "no rule of the previews' base")
        assertEquals("Note", view.script("document.querySelector('.admonitionblock td.icon .title').textContent"))
        assertEquals("uppercase", view.style(".admonitionblock td.icon .title", "text-transform"))
        assertEquals("none", view.style(".admonitionblock td.icon", "border-top-style"))
        assertEquals("rgb(247, 247, 248)", view.style(".listingblock pre", "background-color"))
    }

    @Test
    fun `the table of contents lists the sections and scrolls the page to the one chosen`(robot: FxRobot) {
        val body = (1..30).joinToString("\n\n") { "Paragraph $it of the section." }
        val text = "= Guide\n\n== Alpha\n\n$body\n\n== Beta\n\n$body\n\n=== Gamma\n\n$body\n"
        val view = open(robot, text)
        awaitText(view, "h1", "Guide")
        val gamma = text.lines().indexOf("=== Gamma")
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        val toc = checkNotNull(view.toc)

        robot.interact { toc.open() }
        assertEquals(listOf("Guide", "Alpha", "Beta", "Gamma"), toc.list.items.map { it.text })
        robot.interact { toc.list.selectionModel.select(3) }
        robot.press(toc.list, KeyCode.ENTER)

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            val top = view.script("document.querySelector('[data-line=\"$gamma\"]').getBoundingClientRect().top")
            abs((top as Number).toDouble()) <= 3.0
        }
    }

    @Test
    fun `the page says the engine is starting until it is ready`(robot: FxRobot) {
        val engine = FakeAsciidocConversions(Platform::runLater)
        val view = open(robot, "Hello", engine)
        awaitText(view, "p", "Starting Asciidoctor…")

        engine.becomeReady()

        awaitText(view, "p", "Hello")
    }

    /** Records what the view asks of the IDE. */
    private class RecordingHost : FileViewHost {
        val files = CopyOnWriteArrayList<Path>()

        override fun openFile(file: Path): Boolean = files.add(file)

        override fun openWebPage(uri: URI) {}
    }

    @Test
    fun `a cross reference to another document opens it, one within the page scrolls there`(robot: FxRobot) {
        val body = (1..40).joinToString("\n\n") { "Paragraph $it." }
        val view =
            open(
                robot,
                "= Guide\n\nSee xref:other.adoc#intro[Other] and <<last>>.\n\n$body\n\n[[last]]\n== Last\n\n$body\n",
            )
        val host = RecordingHost()
        robot.interact { view.host = host }
        awaitText(view, "h1", "Guide")
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }

        view.clickLink(0)
        view.clickLink(1)

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            abs((view.script("document.getElementById('last').getBoundingClientRect().top") as Number).toDouble()) <=
                3.0
        }
        assertEquals(listOf(dir.resolve("other.adoc")), host.files)
        assertEquals("", fx { view.webView.engine.location }.orEmpty(), "the page did not navigate")
    }

    /** Waits until the page shows [boxes] task boxes of the editor's current text. */
    private fun awaitBoxes(
        view: PreviewFileView,
        boxes: Int,
    ) = WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS) {
        view.script("document.querySelectorAll('li input[type=checkbox]').length") == boxes &&
            fx { view.pageIsCurrent() }
    }

    /** The point, in the web view, of the centre of the [index]th task box of the page. */
    private fun PreviewFileView.boxPoint(index: Int): Pair<Double, Double> {
        val (x, y) =
            script(
                "(function () { var r = document.querySelectorAll('li input[type=checkbox]')[$index]" +
                    ".getBoundingClientRect(); return (r.left + r.width / 2) + ',' + (r.top + r.height / 2); })()",
            ).toString().split(',').map { it.toDouble() }
        val zoom = fx { webView.zoom }
        return x * zoom to y * zoom
    }

    @Test
    fun `a click on a checklist box flips its item in the source, one after the other`(robot: FxRobot) {
        val text = "= Tasks\n\n* [ ] one\n** [x] two\n"
        val view = open(robot, text)
        robot.interact { view.liveEnabled.set(true) }
        awaitBoxes(view, 2)

        val (x, y) = view.boxPoint(1)
        robot.interact { view.clickAt(x, y, MouseButton.PRIMARY, 1) }
        assertEquals(text.replace("[x] two", "[ ] two"), fx { view.source.text })
        // The next click acts only on a page that shows the new text.
        WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS) {
            view.script("document.querySelectorAll('li input[type=checkbox]:checked').length") == 0 &&
                fx { view.pageIsCurrent() }
        }

        val (x0, y0) = view.boxPoint(0)
        robot.interact { view.clickAt(x0, y0, MouseButton.PRIMARY, 1) }
        assertEquals(text.replace("[x] two", "[ ] two").replace("[ ] one", "[x] one"), fx { view.source.text })
    }

    @Test
    fun `the boxes are painted on the light page and show a pointer`(robot: FxRobot) {
        val view = open(robot, "= Tasks\n\n* [ ] one\n* [x] two\n")
        awaitBoxes(view, 2)

        assertEquals(
            "true,true",
            view.script(
                "Array.from(document.querySelectorAll('li input[type=checkbox]')).map(function (b) {" +
                    " var r = b.getBoundingClientRect(); return r.width > 5 && r.height > 5 && b.disabled &&" +
                    " getComputedStyle(b).visibility == 'visible'; }).join()",
            ),
        )
        assertEquals("pointer", view.style("li input[type=checkbox]", "cursor"))
    }

    private companion object {
        /** The real engine, started once for the class. */
        val shared by lazy { startedEngine() }
    }
}
