package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.WrappingToolbar
import javafx.application.ColorScheme
import javafx.concurrent.Worker
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.SplitPane
import javafx.scene.control.ToggleButton
import javafx.scene.layout.StackPane
import javafx.scene.web.WebEngine
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.io.IOException
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The preview view of a plain preview and of previews that misbehave. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewFileViewUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun show(robot: FxRobot): PreviewFileView {
        val file = dir.resolve("a.prv").apply { writeText("# Title\n") }
        // A WebView must be created on the FX thread, as the editor area does.
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    SplitPreviewViewer().open(
                        file,
                    ) as PreviewFileView
                }.get()
        robot.interact { container.children.setAll(view.node) }
        awaitLoaded(view)
        return view
    }

    private fun awaitLoaded(view: PreviewFileView) {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }.get()
        }
        WaitForAsyncUtils.waitForFxEvents()
    }

    private fun PreviewFileView.script(code: String): Any? =
        WaitForAsyncUtils
            .asyncFx<Any?> {
                webView.engine.executeScript(code)
            }.get()

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun FxRobot.modeButton(mode: PreviewMode) =
        lookup(".preview-mode").queryAllAs(ToggleButton::class.java).single { it.text == mode.label }

    /** Records what the view asks of the IDE. */
    private class RecordingHost : FileViewHost {
        val files = mutableListOf<Path>()
        val pages = mutableListOf<URI>()

        override fun openFile(file: Path): Boolean = files.add(file)

        override fun openWebPage(uri: URI) {
            pages += uri
        }
    }

    @Test
    fun `the toolbar shows the source or the preview alone`(robot: FxRobot) {
        val view = show(robot)
        val split = robot.lookup(".split-pane").queryAs(SplitPane::class.java)

        robot.interact { robot.modeButton(PreviewMode.PREVIEW).fire() }
        assertEquals<List<Node>>(listOf(view.previewPane), split.items)
        assertEquals(PreviewMode.PREVIEW, view.mode.get())

        robot.interact { robot.modeButton(PreviewMode.SOURCE).fire() }
        assertEquals<List<Node>>(listOf(view.source.node), split.items)

        // Clicking the selected mode again keeps it.
        robot.interact { robot.modeButton(PreviewMode.SOURCE).fire() }
        assertTrue(robot.modeButton(PreviewMode.SOURCE).isSelected)
        assertEquals<List<Node>>(listOf(view.source.node), split.items)

        robot.interact { robot.modeButton(PreviewMode.SPLIT).fire() }
        assertEquals<List<Node>>(listOf(view.source.node, view.previewPane), split.items)
    }

    @Test
    fun `the soft wrap button comes first in the toolbar and hides in the preview`(robot: FxRobot) {
        val view = show(robot)
        val toolbar = robot.lookup(".preview-toolbar").queryAs(WrappingToolbar::class.java)
        val button = view.source.softWrapButton

        assertSame(button, toolbar.leading.first())
        assertTrue(button.isVisible && button.isManaged, "visible in Split")

        robot.interact { robot.modeButton(PreviewMode.PREVIEW).fire() }
        assertFalse(button.isVisible || button.isManaged, "hidden in Preview")

        robot.interact { robot.modeButton(PreviewMode.SOURCE).fire() }
        assertTrue(button.isVisible && button.isManaged, "visible in Source")
        assertSame(button, toolbar.leading.first())
    }

    @Test
    fun `the preview follows the colour scheme of the window`(robot: FxRobot) {
        val view = show(robot)

        fun darkAfter(scheme: ColorScheme): Any? {
            robot.interact { container.scene.preferences.colorScheme = scheme }
            return view.script("document.body.classList.contains('dark')")
        }

        assertEquals(true, darkAfter(ColorScheme.DARK))
        assertEquals(false, darkAfter(ColorScheme.LIGHT))
    }

    @Test
    fun `a preview that cannot be loaded says so, and tries again when asked`(robot: FxRobot) {
        var fail = true
        val preview =
            object : Preview {
                override fun load(
                    engine: WebEngine,
                    file: Path,
                    text: String,
                    dark: Boolean,
                    root: Path,
                ) = if (fail) throw IOException("no server") else engine.loadContent("<h1>Loaded</h1>")

                override val hasOwnScript get() = false
            }
        val file = dir.resolve("a.txt").apply { writeText("a") }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    PreviewFileView(file, CoreHighlighters.json, preview)
                }.get()
        robot.interact { container.children.setAll(view.node) }

        assertTrue(robot.lookup(".preview-notice").query<Node>().isVisible)
        assertEquals("The preview could not be shown: no server", view.notice.text)

        fail = false
        robot.interact { robot.lookup(".preview-notice .button").queryButton().fire() }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            view.script("document.querySelector('h1') && document.querySelector('h1').textContent") == "Loaded"
        }
        assertTrue(!robot.lookup(".preview-notice").query<Node>().isVisible)
    }

    @Test
    fun `the divider keeps its place when switching modes`(robot: FxRobot) {
        val view = show(robot)
        val split = robot.lookup(".split-pane").queryAs(SplitPane::class.java)

        robot.interact { split.setDividerPositions(0.3) }
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        robot.interact { view.mode.set(PreviewMode.SPLIT) }

        assertEquals(0.3, split.dividerPositions[0], 0.01)
    }

    @Test
    fun `a stopped zooming preview gives the focus to the source in Split and takes none shown alone`(robot: FxRobot) {
        val view = viewOf(StoppedZoomingPreview)
        robot.interact { container.children.setAll(view.node) }
        assertTrue(view.noticeShown(), "stopped")

        robot.interact { view.focus() }
        assertSame(view.sourceArea, WaitForAsyncUtils.asyncFx<Any?> { container.scene.focusOwner }.get(), "Split")

        robot.interact {
            view.mode.set(PreviewMode.PREVIEW)
            container.requestFocus()
            view.focus()
        }
        WaitForAsyncUtils.waitForFxEvents()
        val owner = WaitForAsyncUtils.asyncFx<Any?> { container.scene.focusOwner }.get()
        assertNotSame(view.webView, owner, "Preview")
        assertNotSame(view.sourceArea, owner, "Preview")
    }

    /** A preview with a script that loads once and then fails, recording whether [themed] got a loaded page. */
    private class FailsLater : Preview {
        val pages = CopyOnWriteArrayList<Boolean>()
        var fail = false

        override fun load(
            engine: WebEngine,
            file: Path,
            text: String,
            dark: Boolean,
            root: Path,
        ) {
            if (fail) throw IOException("no server")
            engine.loadPage("<html><body><script>window.sluide = { setDark: function () {} }</script></body></html>")
        }

        override fun themed(
            dark: Boolean,
            page: WebEngine?,
        ) {
            pages += page != null
        }
    }

    @Test
    fun `a preview is told of a loaded page after its load and of none once its view is stopped`(robot: FxRobot) {
        val preview = FailsLater()
        val view = viewOf(preview)
        robot.interact { container.children.setAll(view.node) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { true in preview.pages }
        assertEquals(false, preview.pages.first(), "before the first page")

        preview.fail = true
        dir.resolve("a.txt").writeText("b")
        robot.interact { view.reload() }
        assertTrue(view.noticeShown(), "stopped")

        assertEquals(false, preview.pages.last(), "no page once stopped")
    }

    /** A preview that keeps what [attach] gave it, like one that computes its page in the background. */
    private class PerViewPreview : Preview {
        val texts = mutableListOf<String>()
        var rerender: (() -> Unit)? = null
        var host: (() -> FileViewHost?)? = null
        var detached = 0
        var attachedBeforeLoad = true

        override fun load(
            engine: WebEngine,
            file: Path,
            text: String,
            dark: Boolean,
            root: Path,
        ) {
            attachedBeforeLoad = attachedBeforeLoad && rerender != null && host != null
            texts += text
            engine.loadContent("<h1>$text ${texts.size}</h1>")
        }

        override val hasOwnScript get() = false

        override fun attach(
            rerender: () -> Unit,
            host: () -> FileViewHost?,
        ) {
            this.rerender = rerender
            this.host = host
        }

        override fun detach() {
            detached++
        }
    }

    private fun viewOf(preview: Preview): PreviewFileView {
        val file = dir.resolve("a.txt").apply { writeText("a") }
        return WaitForAsyncUtils
            .asyncFx<PreviewFileView> { PreviewFileView(file, CoreHighlighters.json, preview) }
            .get()
    }

    private fun PreviewFileView.heading() =
        script("document.querySelector('h1') && document.querySelector('h1').textContent")

    private fun PreviewFileView.noticeShown() = WaitForAsyncUtils.asyncFx<Boolean> { notice.parent.isVisible }.get()

    @Test
    fun `a preview can make its view render again, until the view is disposed`(robot: FxRobot) {
        val preview = PerViewPreview()
        val view = viewOf(preview)
        robot.interact { container.children.setAll(view.node) }
        awaitLoaded(view)
        assertEquals(listOf("a"), preview.texts)
        assertTrue(preview.attachedBeforeLoad, "attach runs before the first load")

        robot.interact { preview.rerender?.invoke() }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.heading() == "a 2" }
        // A further render, if one were wrongly triggered, would follow the heading; nothing marks its absence.
        WaitForAsyncUtils.sleep(200, TimeUnit.MILLISECONDS)
        assertEquals(listOf("a", "a"), preview.texts)
        assertFalse(view.noticeShown(), view.notice.text)

        robot.interact { view.dispose() }
        assertEquals(1, preview.detached)
        robot.interact { preview.rerender?.invoke() }
        robot.interact { view.dispose() }
        assertEquals(listOf("a", "a"), preview.texts)
        assertEquals(1, preview.detached)
    }

    @Test
    fun `a preview rerendering while its page still loads is not taken for a page reloading itself`(robot: FxRobot) {
        val preview = PerViewPreview()
        val view = viewOf(preview)
        robot.interact { container.children.setAll(view.node) }
        // Twice in one pulse, the first load still running.
        robot.interact {
            preview.rerender?.invoke()
            preview.rerender?.invoke()
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.heading() == "a ${preview.texts.size}" }
        // A page mistaken for reloading itself would show its notice after the heading; nothing marks its absence.
        WaitForAsyncUtils.sleep(200, TimeUnit.MILLISECONDS)
        assertEquals("a ${preview.texts.size}", view.heading())
        assertFalse(view.noticeShown(), view.notice.text)
    }

    @Test
    fun `a preview reaches the host of its view`(robot: FxRobot) {
        val preview = PerViewPreview()
        val view = viewOf(preview)
        val host = RecordingHost()
        assertEquals(null, preview.host?.invoke())
        robot.interact { view.host = host }
        assertSame(host, preview.host?.invoke())
        robot.interact { view.dispose() }
    }

    @Test
    fun `a viewer opens each view with the preview it makes for it`(robot: FxRobot) {
        val previews = mutableListOf<PerViewPreview>()
        val viewer =
            object : PreviewFileViewer(setOf("txt"), CoreHighlighters.json, PerViewPreview()) {
                override fun newPreview(): Preview = PerViewPreview().also { previews += it }
            }
        val file = dir.resolve("a.txt").apply { writeText("a") }
        val views = WaitForAsyncUtils.asyncFx<List<Any>> { listOf(viewer.open(file), viewer.open(file)) }.get()
        assertEquals(2, previews.size)
        assertNotSame(previews[0], previews[1])
        robot.interact { views.forEach { (it as PreviewFileView).dispose() } }
        assertEquals(listOf(1, 1), previews.map { it.detached })
    }

    @Test
    fun `a disposed preview stops its page and stays blank`(robot: FxRobot) {
        // A page of the file's own text, as a preview that serves a file would show it.
        val preview =
            object : Preview {
                override fun load(
                    engine: WebEngine,
                    file: Path,
                    text: String,
                    dark: Boolean,
                    root: Path,
                ) = engine.loadContent(text)

                override val hasOwnScript get() = false
            }
        val file = dir.resolve("a.txt").apply { writeText("<h1>Served</h1>") }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    PreviewFileView(
                        file,
                        CoreHighlighters.json,
                        preview,
                    )
                }.get()
        robot.interact { container.children.setAll(view.node) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.heading() == "Served" }

        robot.interact { view.dispose() }
        // A page the view did not start would make it render again; give it the chance.
        WaitForAsyncUtils.sleep(200, TimeUnit.MILLISECONDS)
        WaitForAsyncUtils.waitForFxEvents()

        fun assertBlank() {
            val location = WaitForAsyncUtils.asyncFx<String?> { view.webView.engine.location }.get()
            assertTrue(isPageFromString(location), "blank, not $location")
            assertEquals(null, view.script("document.querySelector('h1')"))
        }
        assertBlank()
        assertTrue(!robot.lookup(".preview-notice").query<Node>().isVisible)

        // Neither a change of the file nor asking to show the page again brings it back.
        file.writeText("<h1>Changed</h1>")
        robot.interact { view.reload() }
        robot.interact { robot.lookup(".preview-notice .button").queryButton().fire() }
        // A load the disposed view must not start would come later; nothing marks its absence.
        WaitForAsyncUtils.sleep(200, TimeUnit.MILLISECONDS)
        WaitForAsyncUtils.waitForFxEvents()
        assertBlank()
    }
}
