package dev.sluide.editors.preview

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.StyledRange
import dev.sluide.editors.core.WindowServices
import javafx.event.Event
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.scene.paint.Color
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * In-place updates of the preview view (ADR 0209): MORPH and SWAP previews turn the shown page into the new one instead
 * of loading it whole. Needs a display, see the `uiTest` Gradle task: the pages are WebKit's, and what stays of the
 * shown page (its window, scroll, selection, folds) only a WebView can tell.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewInPlaceUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    /** Closed after each test, so that a held image request never keeps a page loading for the next one. */
    private val held = HeldImageServer()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun stopServer() = held.close()

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    /** A live view of a file holding [text] with [preview] in [mode], its page loaded. */
    private fun open(
        robot: FxRobot,
        preview: FakeLivePreview,
        text: String = "zero",
        mode: PreviewMode = PreviewMode.PREVIEW,
        limit: Duration = Duration.ofMillis(500),
        name: String = "a.prv",
    ): PreviewFileView {
        val file = dir.resolve(name).apply { writeText(text) }
        val view =
            fx {
                PreviewFileView(
                    file,
                    CoreHighlighters.json,
                    preview,
                    liveFloor = Duration.ofMillis(50),
                    liveLimit = limit,
                )
            }
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(mode)
            view.liveEnabled.set(true)
        }
        awaitPage(view, text)
        return view
    }

    private fun PreviewFileView.script(script: String): Any? = fx { webView.engine.executeScript(script) }

    /** The text the page shows (its `<pre>`'s title holds it whole), or its error; null while none. */
    private fun PreviewFileView.page(): String? =
        script(
            "(function () { var e = document.getElementById('text'); if (e) return e.title;" +
                " e = document.getElementById('error'); return e ? e.textContent : null; })()",
        ) as String?

    private fun awaitPage(
        view: PreviewFileView,
        text: String,
    ) = WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.page() == text }

    private fun FxRobot.edit(
        view: PreviewFileView,
        text: String,
    ) = interact { view.source.replaceText(text) }

    /** Marks the shown page's window: the mark stays only while the page is not loaded again. */
    private fun PreviewFileView.mark() = script("window.__mark = 1")

    private fun PreviewFileView.marked() = script("window.__mark === 1") == true

    private fun PreviewFileView.scrollY() = (script("window.scrollY") as Number).toInt()

    /** A page part so tall that the page scrolls. */
    private val tall = "<div style=\"height: 3000px\"></div>"

    @ParameterizedTest
    @EnumSource(LiveUpdate::class, names = ["MORPH", "SWAP"])
    fun `an update in place keeps the page and its scroll and runs the page's update callbacks once`(
        update: LiveUpdate,
        robot: FxRobot,
    ) {
        val preview = FakeLivePreview(update).apply { appendix = tall }
        val view = open(robot, preview)
        view.mark()
        // A script whose callback fails does not keep the next one from running.
        view.script("sluide.onUpdate(function () { throw new Error('broken'); })")
        view.script("window.__updates = 0; sluide.onUpdate(function () { window.__updates++; })")
        view.script("window.scrollTo(0, 300)")
        view.script("window.__text = document.getElementById('text')")

        robot.edit(view, "one")
        awaitPage(view, "one")
        assertTrue(view.marked(), "the same page")
        assertEquals(
            update == LiveUpdate.MORPH,
            view.script("window.__text === document.getElementById('text')"),
            "a morph keeps the element, a swap replaces it",
        )
        assertEquals(300, view.scrollY())
        assertEquals(1, view.script("window.__updates"))
        assertEquals("one", fx { view.shownText })

        robot.edit(view, "two")
        awaitPage(view, "two")
        assertEquals(2, view.script("window.__updates"))
    }

    @Test
    fun `a morph keeps the selection in an unchanged part and the user's folds, and drops removed attributes`(
        robot: FxRobot,
    ) {
        val folds =
            "<details open id=\"fold\"><summary>fold</summary>inner</details>" +
                "<details id=\"shut\"><summary>shut</summary>inner</details>"
        val preview =
            FakeLivePreview(LiveUpdate.MORPH).apply {
                appendix = "<p id=\"kept\">kept text</p><p id=\"plain\" class=\"a\">x</p>$folds"
            }
        val view = open(robot, preview)
        // The user's folds and selection, as the page records them.
        view.script("document.getElementById('fold').open = false")
        view.script("document.getElementById('shut').open = true")
        view.script(
            "var range = document.createRange(); range.selectNodeContents(document.getElementById('kept'));" +
                " getSelection().removeAllRanges(); getSelection().addRange(range);",
        )
        assertEquals("kept text", view.script("getSelection().toString()"), "selected")

        preview.appendix = "<p id=\"kept\">kept text</p><p id=\"plain\">x</p>$folds"
        robot.edit(view, "one")
        awaitPage(view, "one")

        assertEquals("kept text", view.script("getSelection().toString()"))
        assertEquals(false, view.script("document.getElementById('fold').open"), "closed by the user")
        assertEquals(true, view.script("document.getElementById('shut').open"), "opened by the user")
        assertEquals(false, view.script("document.getElementById('plain').hasAttribute('class')"))
    }

    @Test
    fun `a morph gives a fold that stands for another node the open state of the new page`(robot: FxRobot) {
        fun fold(
            path: String,
            open: Boolean,
        ) = "<details data-path=\"$path\"${if (open) " open" else ""}><summary>$path</summary>x</details>"
        val preview =
            FakeLivePreview(LiveUpdate.MORPH).apply { appendix = fold("/a", true) + fold("/b", true) }
        val view = open(robot, preview)
        view.script("document.querySelector('details[data-path=\"/a\"]').open = false")

        // A new node in front of /a: the elements pair by position, so the one the user closed meets /n.
        preview.appendix = fold("/n", true) + fold("/a", false) + fold("/b", true)
        robot.edit(view, "one")
        awaitPage(view, "one")

        fun open(path: String) = view.script("document.querySelector('details[data-path=\"$path\"]').open")
        assertEquals(true, open("/n"), "the new node opens")
        assertEquals(false, open("/a"), "the user's closed fold stays with its node")
        assertEquals(true, open("/b"))
    }

    @Test
    fun `a morph keeps a drawing of the same source and replaces one of another`(robot: FxRobot) {
        val preview =
            FakeLivePreview(LiveUpdate.MORPH).apply {
                appendix = "<div class=\"diagram\" data-source=\"a -> b\">a -> b</div><span class=\"tex\">x^2</span>"
            }
        val view = open(robot, preview)
        // As an owner's script draws them: the drawing marked with the source it was made from, sized.
        view.script(
            "var d = document.querySelector('.diagram'), t = document.querySelector('.tex');" +
                " d.innerHTML = '<b>drawn</b>'; d.setAttribute('data-drawn', 'a -> b'); d.style.width = '90px';" +
                " t.innerHTML = '<i>typeset</i>'; t.setAttribute('data-drawn', 'x^2');",
        )

        // The same source a line further down: Markdown's blocks carry their line.
        preview.appendix =
            "<div class=\"diagram\" data-source=\"a -> b\" data-line=\"7\">a -> b</div><span class=\"tex\">x^2</span>"
        robot.edit(view, "one")
        awaitPage(view, "one")
        assertEquals("<b>drawn</b>", view.script("document.querySelector('.diagram').innerHTML"))
        assertEquals("7", view.script("document.querySelector('.diagram').getAttribute('data-line')"), "the new line")
        assertEquals("a -> b", view.script("document.querySelector('.diagram').getAttribute('data-drawn')"))
        assertEquals("90px", view.script("document.querySelector('.diagram').style.width"), "the drawing's own")
        assertEquals("<i>typeset</i>", view.script("document.querySelector('.tex').innerHTML"))
        view.script("window.__drawing = document.querySelector('.diagram')")

        preview.appendix = "<div class=\"diagram\" data-source=\"a -> c\">a -> c</div><span class=\"tex\">x^3</span>"
        robot.edit(view, "two")
        awaitPage(view, "two")
        assertEquals("a -&gt; c", view.script("document.querySelector('.diagram').innerHTML"))
        assertEquals(false, view.script("window.__drawing === document.querySelector('.diagram')"), "replaced whole")
        assertEquals("x^3", view.script("document.querySelector('.tex').innerHTML"))
    }

    @Test
    fun `a page whose update in place throws loads whole`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.MORPH)
        val view = open(robot, preview)
        view.mark()
        view.script("sluide.morph = function () { throw new Error('broken'); }")

        robot.edit(view, "one")
        awaitPage(view, "one")

        assertEquals(false, view.marked(), "a new page")
    }

    @Test
    fun `a page without the previews' script loads whole`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.MORPH)
        val view = open(robot, preview)
        view.mark()
        view.script("delete window.sluide")

        robot.edit(view, "one")
        awaitPage(view, "one")

        assertEquals(false, view.marked(), "a new page")
    }

    @Test
    fun `a page with another frame loads whole`(robot: FxRobot) {
        val preview =
            FakeLivePreview(LiveUpdate.MORPH).apply {
                classesOf =
                    { if (it.startsWith("w")) listOf("wide") else emptyList() }
            }
        val view = open(robot, preview)
        view.mark()

        robot.edit(view, "wide")
        awaitPage(view, "wide")

        assertEquals(false, view.marked(), "a new page")
        assertEquals(true, view.script("document.body.classList.contains('wide')"))
    }

    @Test
    fun `an update in place leaves the load to the view, so a load of the page's own afterwards stops it`(
        robot: FxRobot,
    ) {
        val preview = FakeLivePreview(LiveUpdate.MORPH)
        val view = open(robot, preview)
        view.mark()
        robot.edit(view, "one")
        awaitPage(view, "one")
        assertTrue(view.marked(), "updated in place")

        // As a page that reloads itself does: a load the view did not start.
        robot.interact { view.webView.engine.loadPage(PreviewPage.render(org.jsoup.nodes.Element("body"), false)) }

        WaitForAsyncUtils.waitFor(
            10,
            TimeUnit.SECONDS,
        ) { fx { robot.lookup(".preview-notice").query<Node>().isVisible } }
        assertEquals(
            "The page tried to reload itself. It is not shown, so that it cannot keep doing so.",
            fx { view.notice.text },
        )
    }

    @Test
    fun `a stopped view shown again loads its page whole`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.MORPH)
        preview.beforeBuild = { if (it == "boom") throw IllegalStateException("boom") }
        val view = open(robot, preview)
        robot.edit(view, "boom")
        WaitForAsyncUtils.waitFor(
            10,
            TimeUnit.SECONDS,
        ) { fx { robot.lookup(".preview-notice").query<Node>().isVisible } }
        robot.edit(view, "after")

        robot.interact { robot.lookup(".preview-notice .button").queryButton().fire() }

        awaitPage(view, "after")
    }

    @Test
    fun `while a page loads whole the shown text is the page's before it`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.RELOAD)
        val view = open(robot, preview)
        val (address, requested) = held.address to held.requested
        preview.appendix = "<img src=\"$address/held.png\">"

        robot.edit(view, "one")
        assertTrue(requested.await(10, TimeUnit.SECONDS), "the page loads its image")
        assertEquals("zero", fx { view.shownText })
        assertEquals(false, fx { view.pageIsCurrent() })

        held.release()
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.pageIsCurrent() } }
        assertEquals("one", fx { view.shownText })
    }

    @Test
    fun `a page that arrives while a whole load runs shows after it, the newest one, in place`(robot: FxRobot) {
        val preview =
            FakeLivePreview(LiveUpdate.MORPH).apply {
                classesOf =
                    { if (it.startsWith("w")) listOf("wide") else emptyList() }
            }
        val view = open(robot, preview)
        val (address, requested) = held.address to held.requested
        preview.appendix = "<img src=\"$address/held.png\">"
        robot.edit(view, "wA")
        assertTrue(requested.await(10, TimeUnit.SECONDS), "the page loads its image")
        view.mark()

        preview.appendix = ""
        robot.edit(view, "wB")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { "wB" in preview.built }
        robot.edit(view, "wC")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { "wC" in preview.built }
        // The build's result reaches the FX thread right after the build.
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals("wA", view.page(), "not while the load runs")

        held.release()
        awaitPage(view, "wC")
        assertTrue(view.marked(), "in place, into the loaded page")
        assertEquals(listOf("zero", "wA", "wC"), preview.shown)
    }

    /**
     * A view of [preview] whose page of "wA" (another frame) loads whole and stays loading, and whose page of "wB" waits
     * for that load; returns the view and the held image's server.
     */
    private fun waitingBehindLoad(
        robot: FxRobot,
        preview: FakeLivePreview,
    ): Pair<PreviewFileView, String> {
        preview.classesOf = { if (it.startsWith("w")) listOf("wide") else emptyList() }
        val view = open(robot, preview)
        val (address, requested) = held.address to held.requested
        preview.appendix = "<img src=\"$address/held.png\">"
        robot.edit(view, "wA")
        assertTrue(requested.await(10, TimeUnit.SECONDS), "the page loads its image")
        preview.appendix = ""
        robot.edit(view, "wB")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { "wB" in preview.built }
        // The build's result reaches the FX thread right after the build.
        WaitForAsyncUtils.waitForFxEvents()
        return view to address
    }

    @ParameterizedTest
    @ValueSource(strings = ["dispose", "wipe"])
    fun `a page that waits for a load is dropped when the view is disposed or wiped`(
        end: String,
        robot: FxRobot,
    ) {
        val preview = FakeLivePreview(LiveUpdate.MORPH)
        val (view, _) = waitingBehindLoad(robot, preview)

        robot.interact { if (end == "dispose") view.dispose() else view.wipe() }
        // The blank page the view loads cancels the running load.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.page() == null }
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(listOf("zero", "wA"), preview.shown, "wB never shown")
        assertEquals(null, view.page())
        if (end == "wipe") assertEquals(null, view.remembered("loadingText"), "no text left in memory")
    }

    /** The view's private field [name], which no API shows. */
    private fun PreviewFileView.remembered(name: String): Any? =
        fx {
            PreviewFileView::class.java
                .getDeclaredField(name)
                .apply { isAccessible = true }
                .get(this)
        }

    @Test
    fun `a page that waits for a load is dropped when the page goes elsewhere on its own`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.MORPH)
        val (view, address) = waitingBehindLoad(robot, preview)

        // No input of the user's: the view stops.
        robot.interact { view.webView.engine.executeScript("location.href = '$address/elsewhere'") }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.notice.text.startsWith("The page tried to go") } }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.page() == null }
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(listOf("zero", "wA"), preview.shown, "wB never shown")
    }

    @Test
    fun `a page that waits for a load the user left loads whole`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.MORPH)
        val (view, address) = waitingBehindLoad(robot, preview)

        // The user follows a link of the page: it goes elsewhere, and the view shows its page again.
        robot.interact {
            Event.fireEvent(view.webView, primaryMouseEvent(MouseEvent.MOUSE_PRESSED))
            view.webView.engine.executeScript("location.href = '$address/elsewhere'")
        }

        awaitPage(view, "wB")
    }

    @Test
    fun `the source's highlight is marked again after an update in place`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.MORPH, mirrorsHighlights = true)
        val view = open(robot, preview, text = "abcdefgh")
        val editors = mutableListOf<ExtensibleCodeEditor>()
        robot.interact { view.host = extending(editors) }

        robot.interact {
            view.source.replaceText("abcdefghX")
            // Not marked yet: the page is not the editor's text.
            editors.single().overlay("read-aloud", listOf(StyledRange(2, 5, "speech-word")))
        }
        assertEquals(null, view.highlighted())
        awaitPage(view, "abcdefghX")

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.highlighted() == "cde" }
    }

    /** The text marked as the spoken word in the page, or null. */
    private fun PreviewFileView.highlighted(): Any? =
        script(
            "(function () { var h = CSS.highlights.get('mark-speech-word'), text = null;" +
                " if (h) h.forEach(function (r) { text = r.toString(); }); return text; })()",
        )

    /** A host whose window has code editor extensions that collect the editors they extend into [editors]. */
    private fun extending(editors: MutableList<ExtensibleCodeEditor>) =
        object : FileViewHost {
            override val projectFolder: Path? get() = null

            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {}

            override fun <T : Any> windowService(type: Class<T>): T? =
                WindowServices()
                    .apply {
                        register(
                            CodeEditorExtensions::class.java,
                            CodeEditorExtensions().apply {
                                add {
                                    editors += it
                                    null
                                }
                            },
                        )
                    }.get(type)
        }

    @Test
    fun `side by side an update in place scrolls to the source's top line`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.MORPH, syncsScroll = true).apply { appendix = tall }
        val view = open(robot, preview, mode = PreviewMode.SPLIT)
        view.mark()
        val building = CountDownLatch(1)
        val built = CountDownLatch(1)
        preview.beforeBuild = {
            if (it == "one") {
                building.countDown()
                built.await(10, TimeUnit.SECONDS)
            }
        }

        robot.edit(view, "one")
        // Scrolled after the edit, whose own scroll sync has run by now: only the update scrolls back.
        assertTrue(building.await(10, TimeUnit.SECONDS))
        WaitForAsyncUtils.waitForFxEvents()
        view.script("window.scrollTo(0, 300)")
        assertEquals(300, view.scrollY())
        built.countDown()
        awaitPage(view, "one")

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.scrollY() == 0 }
        assertTrue(view.marked(), "in place")
    }

    @Test
    fun `a zooming page's zoom is applied again after an update in place`(robot: FxRobot) {
        val preview =
            FakeLivePreview(LiveUpdate.MORPH, zooms = true).apply {
                classesOf = { listOf("zoomable") }
                appendix = "<img id=\"image\" src=\"$PIXEL\">"
            }
        val view = open(robot, preview)
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            view.script("document.getElementById('image').style.width") !=
                ""
        }
        view.mark()

        robot.edit(view, "one")
        awaitPage(view, "one")

        assertTrue(view.marked(), "in place")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            view.script("document.getElementById('image').style.width") ==
                "1px"
        }
    }

    @Test
    fun `an update in place is measured, and a slow one turns live updates off`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.MORPH)
        // The slow build is the input: it alone makes the update take longer than the limit.
        preview.beforeBuild = { if (it.startsWith("slow")) Thread.sleep(150) }
        val view = open(robot, preview, limit = Duration.ofMillis(100))
        view.mark()

        robot.edit(view, "slow!!")
        awaitPage(view, "slow!!")

        assertTrue(view.marked(), "in place")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.liveBlocked.get() } }
    }

    @Test
    fun `a morphed page paints its new content`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.MORPH).apply { appendix = box("rgb(255, 0, 0)") }
        val view = open(robot, preview)
        view.mark()
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.boxPixel().red > 0.9 }

        preview.appendix = box("rgb(0, 0, 255)")
        robot.edit(view, "one")
        awaitPage(view, "one")

        assertTrue(view.marked(), "in place")
        // Painting follows the script by a frame or more.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.boxPixel().let { it.blue > 0.9 && it.red < 0.1 } }
    }

    private fun box(color: String) = "<div id=\"box\" style=\"width: 50px; height: 50px; background: $color\"></div>"

    /** The pixel in the middle of the page's box, as painted. */
    private fun PreviewFileView.boxPixel(): Color {
        val left = (script("document.getElementById('box').getBoundingClientRect().left") as Number).toInt()
        val top = (script("document.getElementById('box').getBoundingClientRect().top") as Number).toInt()
        return fx { webView.snapshot(null, null).pixelReader.getColor(left + 25, top + 25) }
    }

    @ParameterizedTest
    @EnumSource(LiveUpdate::class, names = ["MORPH", "SWAP"])
    fun `hostile text and markup show in place as a whole load shows them, and no script runs`(
        update: LiveUpdate,
        robot: FxRobot,
    ) {
        val hostile =
            "\"q'uote\" </script><script>window.__ran = 1</script> \\ 🚀 " +
                "<img src=x onerror=\"window.__ran = 2\">"
        // Raw markup in the body too: its inline script does not run in place (a whole load would run it).
        val markup =
            "<script>window.__ran = 3</script>" +
                "<p id=\"emoji\" title=\"a &quot;🚀&quot; b\">a 🚀 b 🇩🇪</p>"
        val preview = FakeLivePreview(update)
        val view = open(robot, preview)
        view.mark()

        preview.appendix = markup
        robot.edit(view, hostile)
        awaitPage(view, hostile)
        assertTrue(view.marked(), "in place")
        // An inline script would have run during the update.
        assertEquals(true, view.script("window.__ran === undefined"), "no script of the text ran")
        val inPlace = view.script(SHOWN)

        val whole = open(robot, preview, text = hostile, name = "b.prv")
        assertEquals(whole.script(SHOWN), inPlace)
    }

    private companion object {
        /** The markup of the text's and the emoji's element, as the page holds them. */
        const val SHOWN = "document.getElementById('text').outerHTML + document.getElementById('emoji').outerHTML"

        /** A PNG of one pixel. */
        const val PIXEL =
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAE" +
                "hQGAhKmMIQAAAABJRU5ErkJggg=="
    }
}
