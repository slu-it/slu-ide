package dev.sluide.editors.markdown

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.ViewActivity
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.markdown.TestFences
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.RequestRecorder
import dev.sluide.editors.preview.clickAt
import dev.sluide.editors.preview.sourceArea
import javafx.beans.property.SimpleObjectProperty
import javafx.concurrent.Worker
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.IndexRange
import javafx.scene.control.Label
import javafx.scene.control.SplitPane
import javafx.scene.control.ToggleButton
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.util.Subscription
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.moveTo
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The Markdown preview view, with a real WebView. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MarkdownFileViewUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun show(
        robot: FxRobot,
        markdown: String,
    ): Pair<Path, PreviewFileView> {
        val file = dir.resolve("README.md").apply { writeText(markdown) }
        // A WebView must be created on the FX thread, as the editor area does.
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    MarkdownFileViewer(TestHighlighters.registry, TestFences.registry).open(file) as PreviewFileView
                }.get()
        robot.interact { container.children.setAll(view.node) }
        awaitLoaded(view)
        return file to view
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

    private val tasksDocument = "Intro\n\n- [ ] one\n- [x] two\n"

    /** The web view's point of the centre of the [index]th task box of the page. */
    private fun PreviewFileView.boxPoint(index: Int): Pair<Double, Double> {
        val (x, y) =
            script(
                "(function () { var r = document.querySelectorAll('li input[type=checkbox]')[$index]" +
                    ".getBoundingClientRect(); return (r.left + r.width / 2) + ',' + (r.top + r.height / 2); })()",
            ).toString().split(',').map { it.toDouble() }
        return x to y
    }

    private fun FxRobot.modeButton(mode: PreviewMode) =
        lookup(".preview-mode").queryAllAs(ToggleButton::class.java).single { it.text == mode.label }

    /** Counts the page loads that start from now on. */
    private fun PreviewFileView.countLoads(): AtomicInteger {
        val loads = AtomicInteger()
        WaitForAsyncUtils
            .asyncFx {
                webView.engine.loadWorker.stateProperty().subscribe { state ->
                    if (state == Worker.State.RUNNING) loads.incrementAndGet()
                }
            }.get()
        return loads
    }

    @Test
    fun `shows the highlighted source beside the rendered preview`(robot: FxRobot) {
        val (_, view) = show(robot, "# Hello *world*\n\n| a |\n|---|\n| 1 |\n")

        val split = robot.lookup(".split-pane").queryAs(SplitPane::class.java)
        assertEquals<List<Node>>(listOf(view.source.node, view.previewPane), split.items)
        assertTrue(robot.modeButton(PreviewMode.SPLIT).isSelected)
        val area = robot.lookup(".code-area").queryAs(CodeArea::class.java)
        assertTrue("keyword" in area.getStyleOfChar(1))
        assertEquals("Hello world", view.script("document.querySelector('h1').textContent"))
        assertEquals("1", view.script("document.querySelector('td').textContent"))
    }

    @Test
    fun `a view opened source-only shows its source and fetches no remote image, one the user opens does`(
        robot: FxRobot,
    ) {
        RequestRecorder().use { server ->
            val agents = dir.resolve("agents.md").apply { writeText("![](${server.url("/agents.png")})\n") }
            val users = dir.resolve("users.md").apply { writeText("![](${server.url("/users.png")})\n") }
            val viewer = MarkdownFileViewer(TestHighlighters.registry, TestFences.registry)
            val sourceOnly = fx { viewer.openSourceOnly(agents) as PreviewFileView }
            val opened = fx { viewer.open(users) as PreviewFileView }
            robot.interact { container.children.setAll(sourceOnly.node, opened.node) }
            assertTrue(server.await("/users.png"), "the page of the view the user opens fetches its image")

            // The signal that the source-only view fetched nothing: had it rendered when it opened, its page would be
            // built and loaded long before the other view's second page, built after it on the same thread.
            users.writeText("![](${server.url("/later.png")})\n")
            robot.interact { opened.reload() }
            assertTrue(server.await("/later.png"), "the other view's second page fetches its image")
            awaitLoaded(opened)

            assertEquals(listOf("/users.png", "/later.png"), server.requested)
            assertEquals(PreviewMode.SOURCE, fx { sourceOnly.mode.get() })
            assertEquals(null, fx { sourceOnly.webView.scene }, "only the source shows")
            robot.interact {
                sourceOnly.dispose()
                opened.dispose()
            }
        }
    }

    @Test
    fun `a preview without a limitation shows no banner`(robot: FxRobot) {
        show(robot, "# \uD83D\uDE80 Headline\n")

        assertFalse(robot.lookup(".preview-banner").queryAll<Node>().any { it.isVisible && it.isManaged })
    }

    @Test
    fun `an emoji in a heading reaches the page as one code point`(robot: FxRobot) {
        val (_, view) = show(robot, "# 🚀 Headline\n")

        assertEquals(
            "1f680",
            view.script("Array.from(document.querySelector('h1').textContent)[0].codePointAt(0).toString(16)"),
        )
        // The emoji sits in its own span, which JavaFX's WebKit on macOS needs to lay out the rest of the text.
        assertEquals("🚀", view.script("document.querySelector('h1 span[data-emoji]').textContent"))
        assertEquals("🚀 Headline", view.script("document.querySelector('h1').textContent"))
    }

    @Test
    fun `reload updates source and preview`(robot: FxRobot) {
        val (file, view) = show(robot, "# Before\n")

        file.writeText("# After\n")
        robot.interact { view.reload() }
        awaitLoaded(view)

        assertEquals("# After\n", robot.lookup(".code-area").queryAs(CodeArea::class.java).text)
        assertEquals("After", view.script("document.querySelector('h1').textContent"))
    }

    @Test
    fun `the source is edited and the preview renders it when saved`(robot: FxRobot) {
        val (file, view) = show(robot, "# Before\n")

        val loads = view.countLoads()

        robot.interact { view.sourceArea.replaceText(2, 8, "After") }
        assertTrue(view.dirty.get())
        assertEquals(0, loads.get(), "unsaved edits load nothing")
        assertEquals("Before", view.script("document.querySelector('h1').textContent"), "unsaved edits do not render")

        robot.interact { view.save() }
        awaitLoaded(view)

        assertEquals("# After\n", file.readText())
        assertFalse(view.dirty.get())
        assertEquals("After", view.script("document.querySelector('h1').textContent"))
    }

    @Test
    fun `keeping unsaved edits over a change on disk renders the file's new text`(robot: FxRobot) {
        val (file, view) = show(robot, "# Before\n")
        robot.interact { view.sourceArea.replaceText(2, 8, "Mine") }
        file.writeText("# Theirs\n")
        val loads = view.countLoads()
        robot.interact { view.reload() }
        assertEquals(0, loads.get(), "the conflict loads nothing")
        assertEquals("Before", view.script("document.querySelector('h1').textContent"), "the conflict renders nothing")

        robot.interact {
            robot
                .lookup(".editor-banner .button")
                .queryAllAs(Button::class.java)
                .single { it.text == "Keep mine" }
                .fire()
        }
        awaitLoaded(view)

        assertEquals("Theirs", view.script("document.querySelector('h1').textContent"))
        assertEquals("# Mine\n", view.sourceArea.text)
    }

    /** Paragraph `i` (1-based) is on source line `2 * (i - 1)`. */
    private val longDocument = (1..200).joinToString("\n\n") { "Paragraph $it" } + "\n"

    /** How far the block starting at source [line] is from the top of the preview, in pixels. */
    private fun PreviewFileView.offsetOf(line: Int) =
        (script("document.querySelector('[data-line=\"$line\"]').getBoundingClientRect().top") as Number).toDouble()

    @Test
    fun `a long document opens at its top`(robot: FxRobot) {
        val (_, view) = show(robot, longDocument)
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(0, view.sourceArea.firstVisibleParToAllParIndex())
        assertEquals(0.0, (view.script("window.scrollY") as Number).toDouble())
    }

    @Test
    fun `side by side, the preview scrolls with the source`(robot: FxRobot) {
        val (_, view) = show(robot, longDocument)

        robot.interact { view.sourceArea.showParagraphAtTop(100) }

        assertTrue((view.script("window.scrollY") as Number).toDouble() > 100.0)
        assertEquals(0.0, view.offsetOf(100), 5.0)
    }

    @Test
    fun `after a reload the preview keeps its place`(robot: FxRobot) {
        val (file, view) = show(robot, longDocument)
        robot.interact { view.sourceArea.showParagraphAtTop(60) }

        file.writeText(longDocument + "\nAdded\n")
        robot.interact { view.reload() }
        awaitLoaded(view)
        assertEquals(0.0, view.offsetOf(60), 5.0)

        // Shown alone, the preview goes back to its own scroll position.
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        view.script("window.scrollTo(0, 700)")
        file.writeText(longDocument + "\nChanged\n")
        robot.interact { view.reload() }
        awaitLoaded(view)
        assertEquals(700.0, (view.script("window.scrollY") as Number).toDouble(), 1.0)
    }

    @Test
    fun `math is typeset by KaTeX`(robot: FxRobot) {
        val (_, view) = show(robot, "Inline \$a^2\$ and\n\n\$\$\n\\frac{1}{2}\n\$\$\n")

        assertEquals(2, (view.script("document.querySelectorAll('.math .katex').length") as Number).toInt())
        assertEquals(1, (view.script("document.querySelectorAll('.katex-display .mfrac').length") as Number).toInt())
        // The bundled fonts load (JavaFX's WebKit loads woff from data URIs, but not woff2).
        view.script(
            "window.fontsLoaded = null; document.fonts.load('16px KaTeX_Main')" +
                ".then(function (faces) { window.fontsLoaded = faces.length; }, function () { window.fontsLoaded = -1; })",
        )
        WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS) { view.script("window.fontsLoaded") != null }
        assertEquals(1, (view.script("window.fontsLoaded") as Number).toInt())
    }

    /** A host whose window has [extensions]. */
    private fun extending(extensions: CodeEditorExtensions) =
        object : FileViewHost {
            private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
        }

    @Test
    fun `items and activity of the source's extensions show in the toolbar and on the tab`(robot: FxRobot) {
        val (_, view) = show(robot, "# Hi\n")
        val editors = mutableListOf<ExtensibleCodeEditor>()
        robot.interact {
            view.host =
                extending(
                    CodeEditorExtensions().apply {
                        add {
                            editors += it
                            AutoCloseable {}
                        }
                    },
                )
        }
        val editor = editors.single()
        val toolbar = robot.lookup(".preview-toolbar").query<WrappingToolbar>()
        val item = Label("Read")
        WaitForAsyncUtils.asyncFx<AutoCloseable> { editor.addToolbarItems(listOf(item)) }.get()
        WaitForAsyncUtils.waitForFxEvents()

        val toc = robot.lookup(".toc-button").query<Node>()

        // The leading entry that holds a node: the node itself or the group around it.
        fun entry(node: Node) = generateSequence(node) { it.parent }.first { it in toolbar.leading }
        fx {
            assertEquals(
                toolbar.leading.indexOf(entry(toc)) + 1,
                toolbar.leading.indexOf(entry(item)),
                "after the first group",
            )
            assertTrue(item.layoutBounds.width > 0.0 && item.localToScene(0.0, 0.0).x > toc.localToScene(0.0, 0.0).x)
        }

        assertEquals(ViewActivity.NONE, fx { view.activity.value })
        val running = SimpleObjectProperty(ViewActivity.RUNNING)
        val subscription = WaitForAsyncUtils.asyncFx<Subscription> { editor.addActivity(running) }.get()
        assertEquals(ViewActivity.RUNNING, fx { view.activity.value })
        robot.interact { subscription.unsubscribe() }
        assertEquals(ViewActivity.NONE, fx { view.activity.value })
    }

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
    fun `clicked links open through the host and never inside the preview`(robot: FxRobot) {
        val (_, view) =
            show(
                robot,
                "# Title\n\n[web](https://example.com/x) [doc](docs/other.md#part) [here](#title)\n",
            )
        val host = RecordingHost()
        robot.interact { view.host = host }
        val page = view.script("location.href")

        for (i in 0..2) view.script("document.querySelectorAll('a')[$i].click()")
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(listOf(URI("https://example.com/x")), host.pages)
        assertEquals(listOf(dir.resolve("docs/other.md")), host.files)
        assertEquals(page, view.script("location.href"))
    }

    @Test
    fun `a moved file keeps its unsaved source, is saved at its new path and links from there`(robot: FxRobot) {
        val (file, view) = show(robot, "# Before\n\n[other](other.md)\n")
        val host = RecordingHost()
        robot.interact { view.host = host }
        robot.interact { view.sourceArea.replaceText(2, 8, "After") }
        val moved = dir.resolve("docs").createDirectories().resolve("guide.md")
        file.moveTo(moved)

        robot.interact { assertTrue(view.moved(moved)) }
        awaitLoaded(view)

        assertTrue(view.dirty.get())
        assertEquals("Before", view.script("document.querySelector('h1').textContent"), "the saved text renders")
        robot.interact { view.save() }
        awaitLoaded(view)
        assertEquals("# After\n\n[other](other.md)\n", moved.readText())
        assertFalse(file.exists(), "nothing is written at the old path")
        assertEquals("After", view.script("document.querySelector('h1').textContent"))
        view.script("document.querySelector('a').click()")
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals(listOf(dir.resolve("docs/other.md")), host.files)
    }

    @Test
    fun `anchors scroll within the preview`(robot: FxRobot) {
        val (_, view) =
            show(
                robot,
                "[last](#paragraph-200)\n\n" + longDocument.replace("Paragraph 200", "## Paragraph 200"),
            )
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }

        view.script("document.querySelector('a').click()")
        // The scroll is the anchor's effect; a navigation would start in the pulses after it.
        WaitForAsyncUtils.waitFor(
            10,
            TimeUnit.SECONDS,
        ) { (view.script("window.scrollY") as Number).toDouble() > 1000.0 }
        WaitForAsyncUtils.waitForFxEvents()
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals("", WaitForAsyncUtils.asyncFx<String?> { view.webView.engine.location }.get().orEmpty())
        assertTrue((view.script("window.scrollY") as Number).toDouble() > 1000.0)
        assertEquals("Paragraph 200", view.script("document.getElementById('paragraph-200').textContent"))
    }

    @Test
    fun `a preview that navigated on its own stops until shown again`(robot: FxRobot) {
        val (_, view) = show(robot, "# Mine\n")
        val host = RecordingHost()
        robot.interact { view.host = host }
        val other = dir.resolve("other.html").apply { writeText("<h1>Other</h1>") }

        // No click or key press before: not the user's navigation.
        robot.interact { view.webView.engine.load(other.toUri().toString()) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { robot.lookup(".preview-notice").query<Node>().isVisible }.get()
        }

        assertTrue(robot.lookup(".preview-notice").query<Node>().isVisible)
        assertTrue("other.html" in view.notice.text)
        assertEquals(emptyList(), host.files)

        robot.interact { robot.lookup(".preview-notice .button").queryButton().fire() }
        awaitLoaded(view)
        assertTrue(!robot.lookup(".preview-notice").query<Node>().isVisible)
        assertEquals("Mine", view.script("document.querySelector('h1').textContent"))
        assertEquals("function", view.script("typeof sluideBridge.open"))
    }

    @Test
    fun `a Markdown file in Split gives the focus to its source, in Preview to the preview`(robot: FxRobot) {
        val (_, view) = show(robot, "# Title\n")
        WaitForAsyncUtils.waitForFxEvents()
        assertNotSame(
            view.webView,
            WaitForAsyncUtils.asyncFx<Any?> { container.scene.focusOwner }.get(),
            "not on its own",
        )

        robot.interact { view.focus() }
        assertSame(view.sourceArea, WaitForAsyncUtils.asyncFx<Any?> { container.scene.focusOwner }.get(), "Split")

        robot.interact {
            view.mode.set(PreviewMode.PREVIEW)
            view.focus()
        }
        WaitForAsyncUtils.waitForFxEvents()
        assertSame(view.webView, WaitForAsyncUtils.asyncFx<Any?> { container.scene.focusOwner }.get(), "Preview")
    }

    @Test
    fun `showLine and showPosition switch Preview to Split, go to the line and focus the source`(robot: FxRobot) {
        val (_, view) = show(robot, longDocument)
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }

        robot.interact { view.showLine(40) }

        assertEquals(PreviewMode.SPLIT, view.mode.get())
        assertEquals(40, WaitForAsyncUtils.asyncFx<Int> { view.sourceArea.currentParagraph }.get())
        assertSame(view.sourceArea, WaitForAsyncUtils.asyncFx<Any?> { container.scene.focusOwner }.get())

        robot.interact {
            view.mode.set(PreviewMode.PREVIEW)
            view.showPosition(50, 4)
        }

        assertEquals(PreviewMode.SPLIT, view.mode.get())
        assertEquals(
            50 to 4,
            WaitForAsyncUtils
                .asyncFx<Pair<Int, Int>> { view.sourceArea.currentParagraph to view.sourceArea.caretColumn }
                .get(),
        )
    }

    private val wordsDocument = "Intro\n\nalpha beta gamma\n"

    /** Double-clicks the middle of the word [word] of the page, as the pointer's last click of two. */
    private fun doubleClickWord(
        view: PreviewFileView,
        word: String,
    ) {
        val point =
            view
                .script(
                    """
                    (function () {
                        var text = document.querySelector('p[data-line="2"] span[data-o]').firstChild;
                        var at = text.data.indexOf('$word');
                        var range = document.createRange();
                        range.setStart(text, at);
                        range.setEnd(text, at + ${word.length});
                        var box = range.getBoundingClientRect();
                        return (box.left + box.width / 2) + ',' + (box.top + box.height / 2);
                    })()
                    """.trimIndent(),
                ).toString()
                .split(',')
                .map { it.toDouble() }
        val zoom = fx { view.webView.zoom }
        fx { view.clickAt(point[0] * zoom, point[1] * zoom) }
        WaitForAsyncUtils.waitForFxEvents()
    }

    private fun PreviewFileView.awaitSourceFocus() {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { container.scene.focusOwner === sourceArea } }
    }

    @Test
    fun `a double-click on a word in Split puts the source caret in that word and focuses the source`(robot: FxRobot) {
        val (_, view) = show(robot, wordsDocument)
        val beta = wordsDocument.indexOf("beta")

        doubleClickWord(view, "beta")

        view.awaitSourceFocus()
        val caret = fx { view.sourceArea.caretPosition }
        assertTrue(caret in beta + 1..beta + 3, "caret $caret inside beta at $beta")
        assertEquals(IndexRange(caret, caret), fx { view.sourceArea.selection })
        assertEquals(PreviewMode.SPLIT, view.mode.get())
    }

    @Test
    fun `a double-click on a word of a zoomed preview puts the source caret in that word`(robot: FxRobot) {
        val (_, view) = show(robot, wordsDocument)
        robot.interact { view.webView.zoom = 2.0 }
        val gamma = wordsDocument.indexOf("gamma")

        doubleClickWord(view, "gamma")

        view.awaitSourceFocus()
        assertTrue(fx { view.sourceArea.caretPosition } in gamma + 1..gamma + 4)
    }

    @Test
    fun `a double-click on a link does not move the source caret or the mode`(robot: FxRobot) {
        val (_, view) = show(robot, "[linked words](#h)\n")
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        val box =
            view
                .script(
                    "(function () { var r = document.querySelector('a').getBoundingClientRect(); return (r.left + r.width / 2) + ',' + (r.top + r.height / 2); })()",
                ).toString()
                .split(',')
                .map {
                    it.toDouble()
                }

        robot.interact { view.clickAt(box[0], box[1]) }

        assertEquals(PreviewMode.PREVIEW, view.mode.get())
        assertEquals(0, fx { view.sourceArea.caretPosition })
    }

    @Test
    fun `a double-click with unsaved changes goes to the start of the line of the block`(robot: FxRobot) {
        val (_, view) = show(robot, wordsDocument)
        robot.interact { view.source.replaceText("Intro!\n\nalpha beta gamma\n") }
        assertTrue(view.dirty.get())

        doubleClickWord(view, "beta")

        view.awaitSourceFocus()
        assertEquals(8, fx { view.sourceArea.caretPosition }, "the start of line 2 of the unsaved text")
    }

    @Test
    fun `a click on a task box in the preview flips it in the source and a second click flips it back`(robot: FxRobot) {
        val (_, view) = show(robot, tasksDocument)
        robot.interact { view.liveEnabled.set(true) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.pageIsCurrent() } }

        val (x, y) = view.boxPoint(0)
        robot.interact { view.clickAt(x, y, clickCount = 1) }

        assertEquals("Intro\n\n- [x] one\n- [x] two\n", fx { view.source.text })
        // The click's live update morphs the page; a click is only taken while the page shows the editor's text.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.pageIsCurrent() } }
        robot.interact { view.clickAt(x, y, clickCount = 1) }
        assertEquals(tasksDocument, fx { view.source.text })
    }

    @Test
    fun `a task box of a Markdown page shows a pointer`(robot: FxRobot) {
        val (_, view) = show(robot, tasksDocument)
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.pageIsCurrent() } }

        assertEquals(
            "pointer",
            view.script("getComputedStyle(document.querySelector('li input[type=checkbox]')).cursor"),
        )
    }
}
