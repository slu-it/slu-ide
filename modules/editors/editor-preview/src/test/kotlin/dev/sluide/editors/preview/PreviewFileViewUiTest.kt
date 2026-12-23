package dev.sluide.editors.preview

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.ToolbarGroup
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.core.WrappingToolbar
import javafx.application.ColorScheme
import javafx.concurrent.Worker
import javafx.event.Event
import javafx.geometry.Point2D
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.IndexRange
import javafx.scene.control.SplitPane
import javafx.scene.control.ToggleButton
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.scene.web.WebEngine
import javafx.stage.Stage
import org.jsoup.nodes.Element
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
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

    /** WebKit's menu has a Copy too. */
    @Test
    fun `a copy key does not reach a page without a selection, and WebKit's own menu is off`(robot: FxRobot) {
        val view = show(robot)
        assertFalse(fx { view.webView.wouldGet(keyPress(KeyCode.C)) })
        assertFalse(fx { view.webView.isContextMenuEnabled })
    }

    private fun toolbarOf(robot: FxRobot) = robot.lookup(".preview-toolbar").queryAs(WrappingToolbar::class.java)

    /** The group of the toolbar that holds [node] in one of its forms. */
    private fun groupOf(node: Node): ToolbarGroup? =
        generateSequence(node) { it.parent }.filterIsInstance<ToolbarGroup>().firstOrNull()

    @Test
    fun `the soft wrap button comes first in the toolbar and hides in the preview`(robot: FxRobot) {
        val view = show(robot)
        val toolbar = toolbarOf(robot)
        val button = view.source.softWrapButton

        assertSame(groupOf(button), toolbar.leading.first(), "in the first group")
        assertTrue(button.isVisible && button.isManaged, "visible in Split")

        robot.interact { robot.modeButton(PreviewMode.PREVIEW).fire() }
        assertFalse(button.isVisible || button.isManaged, "hidden in Preview")

        robot.interact { robot.modeButton(PreviewMode.SOURCE).fire() }
        assertTrue(button.isVisible && button.isManaged, "visible in Source")
        assertSame(groupOf(button), toolbar.leading.first())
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

    @Test
    fun `a view has Export and Copy Formatted only if its preview has them, Export only for content that may leave`() {
        val plain = viewOf(LinePreview(jumpsToSource = false))
        assertEquals(null, plain.export)
        assertEquals(null, plain.copyFormatted)

        val file = dir.resolve("b.txt").apply { writeText("b") }
        val confidential =
            object : dev.sluide.editors.core.FileContent {
                override fun read(): ByteArray =
                    java.nio.file.Files
                        .readAllBytes(file)

                override fun write(bytes: ByteArray) {}

                override val confidential get() = true
            }
        val kept =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    PreviewFileView(file, CoreHighlighters.json, FakeLivePreview(), content = confidential)
                }.get()
        assertEquals(null, kept.export, "confidential")
        assertTrue(kept.copyFormatted != null, "copies all the same")
        assertTrue(viewOf(FakeLivePreview()).export != null, "a file on disk")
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

    /** A host of a window whose code editors drop files into [dropped] as (files, offset). */
    private fun droppingHost(dropped: MutableList<Pair<List<Path>, Int>>): FileViewHost {
        val extensions =
            CodeEditorExtensions().apply {
                add { editor ->
                    editor.addFileDropHandler { files, offset ->
                        dropped += files to offset
                        true
                    }
                }
            }
        return object : FileViewHost {
            private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }
    }

    /** A point on screen just right of the left edge of the source's character at [offset]. */
    private fun PreviewFileView.sourcePoint(offset: Int): Point2D =
        fx {
            val bounds = sourceArea.getCharacterBoundsOnScreen(offset, offset + 1).orElseThrow()
            Point2D(bounds.minX + 1, bounds.centerY)
        }

    private fun PreviewFileView.previewPoint(): Point2D =
        fx {
            webView.localToScreen(
                webView.width / 2,
                webView.height / 2,
            )
        }

    private fun PreviewFileView.dropCaretShown(): Boolean = fx { sourceArea.lookup(".drop-caret") != null }

    @Test
    fun `files dragged over the source go to the source's drop handlers with the offset under the point`(
        robot: FxRobot,
    ) {
        val view = show(robot)
        val dropped = mutableListOf<Pair<List<Path>, Int>>()
        robot.interact { view.host = droppingHost(dropped) }
        val files = listOf(dir.resolve("x.png"))
        val point = view.sourcePoint(2)
        val target = checkNotNull(view.fileDrop)

        robot.interact { assertTrue(target.dragOver(files, point.x, point.y)) }
        assertTrue(view.dropCaretShown(), "the source shows the insertion caret")
        robot.interact { assertTrue(target.drop(files, point.x, point.y)) }

        assertEquals(listOf(files to 2), dropped)
    }

    @Test
    fun `files dragged over the preview side are refused and the source's caret goes`(robot: FxRobot) {
        val view = show(robot)
        val dropped = mutableListOf<Pair<List<Path>, Int>>()
        robot.interact { view.host = droppingHost(dropped) }
        val files = listOf(dir.resolve("x.png"))
        val inSource = view.sourcePoint(2)
        val inPreview = view.previewPoint()
        val target = checkNotNull(view.fileDrop)

        robot.interact { assertTrue(target.dragOver(files, inSource.x, inSource.y)) }
        robot.interact { assertFalse(target.dragOver(files, inPreview.x, inPreview.y)) }
        assertFalse(view.dropCaretShown(), "the pointer left the source")
        robot.interact { assertFalse(target.drop(files, inPreview.x, inPreview.y)) }

        assertEquals(emptyList(), dropped)
    }

    @Test
    fun `files dragged over the hidden source in Preview mode are refused`(robot: FxRobot) {
        val view = show(robot)
        val dropped = mutableListOf<Pair<List<Path>, Int>>()
        robot.interact { view.host = droppingHost(dropped) }
        val files = listOf(dir.resolve("x.png"))
        val point = view.sourcePoint(2)
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        val target = checkNotNull(view.fileDrop)

        robot.interact { assertFalse(target.dragOver(files, point.x, point.y)) }
        robot.interact { assertFalse(target.drop(files, point.x, point.y)) }

        assertEquals(emptyList(), dropped)
    }

    /** A page that is one tall block of source line 2, which can ask to jump there on a double-click. */
    private class LinePreview(
        override val jumpsToSource: Boolean,
    ) : Preview {
        override fun load(
            engine: WebEngine,
            file: Path,
            text: String,
            dark: Boolean,
            root: Path,
        ) = engine.loadPage(
            PreviewPage.render(
                Element("body")
                    .appendElement("p")
                    .attr("data-line", "2")
                    .attr("style", "height: 300px")
                    .text("block"),
                dark,
            ),
        )
    }

    private fun lineView(
        robot: FxRobot,
        jumps: Boolean,
        mode: PreviewMode,
    ) = viewShowing(robot, LinePreview(jumps), mode)

    /** A view of three lines showing [preview], in [mode]. */
    private fun viewShowing(
        robot: FxRobot,
        preview: Preview,
        mode: PreviewMode,
    ): PreviewFileView {
        val file = dir.resolve("lines.txt").apply { writeText("zero\none\ntwo\n") }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> { PreviewFileView(file, CoreHighlighters.json, preview) }
                .get()
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(mode)
        }
        awaitLoaded(view)
        return view
    }

    @Test
    fun `a double-click in a preview that jumps to the source shows Split with the caret at the block's line`(
        robot: FxRobot,
    ) {
        val view = lineView(robot, jumps = true, PreviewMode.PREVIEW)

        robot.interact { view.clickAt(40.0, 40.0) }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.mode.get() == PreviewMode.SPLIT } }
        assertEquals(9, fx { view.sourceArea.caretPosition }, "the start of line 2")
        assertEquals(IndexRange(9, 9), fx { view.sourceArea.selection })
    }

    @Test
    fun `a double-click in a preview that does not jump to the source changes nothing`(robot: FxRobot) {
        val view = lineView(robot, jumps = false, PreviewMode.PREVIEW)

        robot.interact { view.clickAt(40.0, 40.0) }

        assertEquals(PreviewMode.PREVIEW, view.mode.get())
        assertEquals(0, fx { view.sourceArea.caretPosition })
    }

    @ParameterizedTest
    @CsvSource("PRIMARY, 1", "SECONDARY, 2", "SECONDARY, 1", "PRIMARY, 3")
    fun `only a primary double-click jumps to the source`(
        button: MouseButton,
        clickCount: Int,
        robot: FxRobot,
    ) {
        val view = lineView(robot, jumps = true, PreviewMode.PREVIEW)

        robot.interact { view.clickAt(40.0, 40.0, button, clickCount) }

        assertEquals(PreviewMode.PREVIEW, view.mode.get())
        assertEquals(0, fx { view.sourceArea.caretPosition })
    }

    /**
     * Two blocks of 100 px side by side, source line 2 on the left and line 0 on the right, with no margins of their
     * own: the body has no margin and a padding of 16 px 24 px (`preview.css`), so the left block is at CSS x 24 to
     * 124, y 16 to 116.
     */
    private class TwoBlocksPreview : Preview {
        override val jumpsToSource get() = true

        override fun load(
            engine: WebEngine,
            file: Path,
            text: String,
            dark: Boolean,
            root: Path,
        ) = engine.loadPage(
            PreviewPage.render(
                Element("body").apply {
                    val row = appendElement("div").attr("style", "display: flex")
                    for (line in listOf("2", "0")) {
                        row.appendElement("p").attr("data-line", line).text(line).attr(
                            "style",
                            "width: 100px; height: 100px; margin: 0",
                        )
                    }
                },
                dark,
            ),
        )
    }

    @Test
    fun `a double-click in a zoomed preview goes to the block under the pointer`(robot: FxRobot) {
        val view = viewShowing(robot, TwoBlocksPreview(), PreviewMode.PREVIEW)
        robot.interact { view.webView.zoom = 2.0 }

        // The middle of the left block, CSS (74, 66): (148, 132) in the zoomed web view.
        robot.interact { view.clickAt(148.0, 132.0) }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.mode.get() == PreviewMode.SPLIT } }
        assertEquals(9, fx { view.sourceArea.caretPosition }, "the start of line 2")
    }

    @Test
    fun `a double-click on a page place that knows no source line does nothing`(robot: FxRobot) {
        val view = viewShowing(robot, TwoBlocksPreview(), PreviewMode.PREVIEW)

        // Below both blocks: the body has no data-line.
        robot.interact { view.clickAt(40.0, 300.0) }

        assertEquals(PreviewMode.PREVIEW, view.mode.get())
        assertEquals(0, fx { view.sourceArea.caretPosition })
    }

    /** A shown view of a file with headings on lines 0 and 2, whose table of contents is closed. */
    private fun outlineView(robot: FxRobot): PreviewFileView {
        val file = dir.resolve("outline.txt").apply { writeText("# one\nbody\n# two\nmore\n") }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> { PreviewFileView(file, CoreHighlighters.json, OutlinePreview()) }
                .get()
        robot.interact { container.children.setAll(view.node) }
        awaitLoaded(view)
        return view
    }

    private fun PreviewFileView.tocSelection() = fx { checkNotNull(toc).list.selectionModel.selectedIndex }

    private fun PreviewFileView.tocEntries() = fx { checkNotNull(toc).list.items.map { it.text } }

    private fun awaitTrue(condition: () -> Boolean) = WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { condition() }

    @Test
    fun `the table of contents opens on the section of the caret`(robot: FxRobot) {
        val view = outlineView(robot)
        robot.interact { view.source.moveCaretTo(3) }

        robot.interact { checkNotNull(view.toc).open() }

        assertEquals(1, view.tocSelection())
    }

    @Test
    fun `an open table of contents follows the caret and the text`(robot: FxRobot) {
        val view = outlineView(robot)
        robot.interact { checkNotNull(view.toc).open() }
        assertEquals(0, view.tocSelection())

        robot.interact { view.source.moveCaretTo(2) }
        awaitTrue { view.tocSelection() == 1 }

        robot.interact { view.source.replaceText("# one\nbody\n# two\nmore\n# three\n") }
        awaitTrue { view.tocEntries() == listOf("one", "two", "three") }
    }

    @Test
    fun `a press elsewhere in the view closes the table of contents`(robot: FxRobot) {
        val view = outlineView(robot)
        robot.interact { checkNotNull(view.toc).open() }

        robot.interact {
            Event.fireEvent(view.source.node, primaryMouseEvent(MouseEvent.MOUSE_PRESSED))
        }

        assertFalse(fx { checkNotNull(view.toc).isOpen })
    }

    /** An outline of one heading; the page is plain. */
    private class OutlinePreview : Preview {
        override val hasOutline get() = true

        override fun outline(text: String) =
            text.lines().withIndex().filter { it.value.startsWith("#") }.map { (line, text) ->
                Heading(1, text.trimStart('#', ' '), line)
            }

        override fun load(
            engine: WebEngine,
            file: Path,
            text: String,
            dark: Boolean,
            root: Path,
        ) = engine.loadPage(PreviewPage.render(Element("body").text("outline"), dark))
    }

    @Test
    fun `files dragged over the open table of contents are refused, elsewhere over the source they go to it`(
        robot: FxRobot,
    ) {
        val file = dir.resolve("lines.txt").apply { writeText("# zero\none\n# two\n") }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> { PreviewFileView(file, CoreHighlighters.json, OutlinePreview()) }
                .get()
        val dropped = mutableListOf<Pair<List<Path>, Int>>()
        robot.interact {
            container.children.setAll(view.node)
            view.host = droppingHost(dropped)
        }
        awaitLoaded(view)
        val toc = checkNotNull(view.toc)
        val files = listOf(dir.resolve("x.png"))
        val target = checkNotNull(view.fileDrop)
        // Far right of the first line: the source's own place, clear of the overlay at its top left.
        val overText = fx { view.sourceArea.localToScreen(view.sourceArea.width - 40, 20.0) }
        robot.interact { toc.open() }
        val overlay = fx { toc.overlay.localToScreen(toc.overlay.width / 2, toc.overlay.height / 2) }

        robot.interact { assertTrue(target.dragOver(files, overText.x, overText.y)) }
        robot.interact { assertFalse(target.dragOver(files, overlay.x, overlay.y)) }
        assertFalse(view.dropCaretShown(), "the pointer is over the table of contents")
        robot.interact { assertFalse(target.drop(files, overlay.x, overlay.y)) }
        assertEquals(emptyList(), dropped)

        // Closed, the overlay no longer covers the text there.
        robot.interact { toc.close() }
        robot.interact { assertTrue(target.dragOver(files, overlay.x, overlay.y)) }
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
