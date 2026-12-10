package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.AsciidocConversions
import dev.sluide.editors.asciidoc.engine.FakeAsciidocConversions
import dev.sluide.editors.asciidoc.engine.startedEngine
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.press
import dev.sluide.editors.preview.sourceArea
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
import kotlin.test.assertTrue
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
    fun `side by side, the page scrolls with the source`(robot: FxRobot) {
        val view = open(robot, "= Doc\n\n" + (1..200).joinToString("\n\n") { "Paragraph $it." } + "\n")
        awaitText(view, "h1", "Doc")

        // Line 100 is "Paragraph 50.".
        robot.interact { view.sourceArea.showParagraphAtTop(100) }

        val top =
            "[].slice.call(document.querySelectorAll('.paragraph'))" +
                ".filter(function (p) { return p.textContent.trim() == 'Paragraph 50.'; })[0].getBoundingClientRect().top"
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { abs((view.script(top) as Number).toDouble()) <= 5.0 }
        assertTrue((view.script("window.scrollY") as Number).toDouble() > 100.0)
    }

    @Test
    fun `an included file saved on disk renders again`(robot: FxRobot) {
        dir.resolve("part.adoc").writeText("Old part.\n")
        val view = open(robot, "= Guide\n\ninclude::part.adoc[]\n")
        awaitText(view, ".paragraph p", "Old part.")

        dir.resolve("part.adoc").writeText("New part.\n")

        // The macOS JDK polls for changes every 2 s.
        awaitText(view, ".paragraph p", "New part.")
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

    private companion object {
        /** The real engine, started once for the class. */
        val shared by lazy { startedEngine() }
    }
}
