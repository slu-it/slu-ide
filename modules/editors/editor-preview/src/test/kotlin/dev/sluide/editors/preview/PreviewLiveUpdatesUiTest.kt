package dev.sluide.editors.preview

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileContent
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.StyledRange
import dev.sluide.editors.core.WindowServices
import dev.sluide.projectdata.ProjectDataStore
import javafx.application.ColorScheme
import javafx.concurrent.Worker
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Label
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Live updates of the preview view (ADR 0209) with a fake preview that builds its pages off the FX thread. Needs a
 * display, see the `uiTest` Gradle task: the debounce is a JavaFX animation and the pages load in a WebView.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewLiveUpdatesUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    /** Released after each test, so that a held build never blocks the shared build thread for the next one. */
    private val release = CountDownLatch(1)

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    @AfterEach
    fun releaseBuilds() = release.countDown()

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    /** A switch with a store of its own in the temp folder: nothing of the user's is read or written. */
    private fun newLivePreview() =
        LivePreview(ProjectDataStore(dir.resolve("projects"), dir.resolve("shared.json"), emptyList()))

    /** A view of a file holding [text] with [preview], live if [live], its page loaded. */
    private fun open(
        robot: FxRobot,
        preview: FakeLivePreview,
        text: String = "zero",
        live: Boolean = true,
        floor: Duration = Duration.ofMillis(50),
        limit: Duration = Duration.ofMillis(500),
        content: FileContent? = null,
    ): PreviewFileView {
        val file = dir.resolve("a.prv").apply { writeText(text) }
        val view =
            fx {
                if (content == null) {
                    PreviewFileView(file, CoreHighlighters.json, preview, liveFloor = floor, liveLimit = limit)
                } else {
                    PreviewFileView(file, CoreHighlighters.json, preview, content = content, liveFloor = floor)
                }
            }
        robot.interact {
            container.children.setAll(view.node)
            view.liveEnabled.set(live)
        }
        awaitPage(view, page(text, preview))
        return view
    }

    private fun page(
        text: String,
        preview: FakeLivePreview,
    ) = preview.problemOf(text) ?: text

    /** The text the page shows, or its error; null while none. */
    private fun PreviewFileView.page(): String? =
        fx {
            // The DOM, not a script: a preview that offers scripts has them off.
            val document = webView.engine.document
            (document?.getElementById("text") ?: document?.getElementById("error"))?.textContent
        }

    private fun awaitPage(
        view: PreviewFileView,
        text: String,
    ) = WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.page() == text }

    private fun FxRobot.edit(
        view: PreviewFileView,
        text: String,
    ) = interact { view.source.replaceText(text) }

    /** The notice above the page that the last valid text shows, or null while it is hidden. */
    private fun PreviewFileView.problemNotice(): String? =
        fx {
            val banner = node.lookup(".preview-problem")
            if (banner?.isVisible == true) (banner.lookup(".label") as Label).text else null
        }

    /** The background colour of the region of [selector] in the view, as its stylesheet paints it; null: none. */
    private fun PreviewFileView.backgroundOf(selector: String): Any? =
        fx {
            val region = node.lookup(selector) as Region
            region.applyCss()
            region.background
                ?.fills
                ?.firstOrNull()
                ?.fill
        }

    /** Holds the build of [text] on the build thread until the test ends; counts down the returned latch when it starts. */
    private fun FakeLivePreview.hold(text: String): CountDownLatch {
        val started = CountDownLatch(1)
        beforeBuild = {
            if (it == text) {
                started.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        return started
    }

    @Test
    fun `an edit shows once typing pauses, each edit restarting the pause`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview, floor = Duration.ofSeconds(1))

        robot.edit(view, "one")
        // The rhythm of the typing is the input: each edit comes before the last one's pause is over.
        Thread.sleep(600)
        robot.edit(view, "two")
        // Again before the pause is over, but 1.2 s after the first edit.
        Thread.sleep(600)
        robot.edit(view, "three")
        awaitPage(view, "three")

        assertEquals(listOf("zero", "three"), preview.built)
    }

    @Test
    fun `in Source mode an edit builds nothing, and a preview mode shows it at once`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview)

        robot.interact { view.mode.set(PreviewMode.SOURCE) }
        robot.edit(view, "one")
        // Nothing to wait for: the build that must not come would come after the 50 ms pause.
        Thread.sleep(300)
        assertEquals(listOf("zero"), preview.built)

        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        awaitPage(view, "one")
        assertEquals(listOf("zero", "one"), preview.built)
    }

    @Test
    fun `switching to Source keeps the page of the unsaved text and builds nothing`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview)
        robot.edit(view, "one")
        awaitPage(view, "one")
        val prepared = preview.prepared.get()

        // A build of the saved text would be prepared on the FX thread during the switch itself.
        robot.interact { view.mode.set(PreviewMode.SOURCE) }

        assertEquals(prepared, preview.prepared.get())
        assertEquals("one", fx { view.shownText })
    }

    @Test
    fun `a page built from an older text never shows once a newer text is asked for`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview)
        val started = preview.hold("old")

        robot.edit(view, "old")
        assertTrue(started.await(10, TimeUnit.SECONDS))
        robot.edit(view, "new")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { preview.prepared.get() == 3 }
        release.countDown()
        awaitPage(view, "new")

        assertEquals(listOf("zero", "old", "new"), preview.built)
        assertEquals(listOf("zero", "new"), preview.shown)
    }

    @Test
    fun `a text that does not parse keeps the last valid page with a notice, until a text parses`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview)

        robot.edit(view, "!bad")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.problemNotice() != null }
        assertEquals("Showing the last valid text — bad: !bad", view.problemNotice())
        assertEquals("zero", view.page())
        assertFalse(fx { view.node.lookup(".preview-problem").isFocusTraversable }, "not focusable")
        assertEquals(view.backgroundOf(".preview-banner"), view.backgroundOf(".preview-problem"), "the banners' look")
        robot.interact { container.scene.preferences.colorScheme = ColorScheme.DARK }
        assertEquals(view.backgroundOf(".preview-banner"), view.backgroundOf(".preview-problem"), "in dark too")
        robot.interact { container.scene.preferences.colorScheme = ColorScheme.LIGHT }

        robot.edit(view, "fine")
        awaitPage(view, "fine")
        assertEquals(null, view.problemNotice())
    }

    @Test
    fun `a view that shows no valid page yet shows the parser's page without a notice`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview, text = "!broken")
        assertEquals(null, view.problemNotice())

        robot.edit(view, "!worse")
        awaitPage(view, "bad: !worse")
        assertEquals(null, view.problemNotice())
    }

    @Test
    fun `a view whose update is too slow shows saved text only, until its text is under 80 percent`(robot: FxRobot) {
        val preview = FakeLivePreview()
        // The slow build is the input: it alone makes the update take longer than the limit.
        preview.beforeBuild = { if (it.startsWith("slow")) Thread.sleep(150) }
        val view = open(robot, preview, limit = Duration.ofMillis(100))

        robot.edit(view, "slow!!")
        awaitPage(view, "slow!!")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.liveBlocked.get() } }

        robot.edit(view, "slow!!!")
        // Nothing to wait for: the build that must not come would come after the pause, four times the measured
        // update (at least 4 x 150 ms of the slow build).
        Thread.sleep(2500)
        assertEquals(listOf("zero", "slow!!"), preview.built)

        robot.interact { view.moved(dir.resolve("b.prv")) }
        awaitPage(view, "zero")
        robot.interact { view.save() }
        awaitPage(view, "slow!!!")
        robot.interact { view.liveEnabled.set(false) }
        assertFalse(fx { view.liveBlocked.get() }, "not while live preview is off")
        robot.interact { view.liveEnabled.set(true) }
        assertTrue(fx { view.liveBlocked.get() }, "again when on")

        robot.edit(view, "abcd")
        awaitPage(view, "abcd")
        assertFalse(fx { view.liveBlocked.get() })
    }

    @Test
    fun `an update on save is not measured`(robot: FxRobot) {
        val preview = FakeLivePreview()
        // The slow build is the input: measured, it would take longer than the limit.
        preview.beforeBuild = { if (it.startsWith("slow")) Thread.sleep(150) }
        val view = open(robot, preview, live = false, limit = Duration.ofMillis(100))

        robot.edit(view, "slow!!")
        robot.interact { view.save() }
        awaitPage(view, "slow!!")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }
        }
        WaitForAsyncUtils.waitForFxEvents()

        assertFalse(fx { view.liveBlocked.get() })
    }

    @Test
    fun `a view of a page that uses its root loads once when its host brings the live switch`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.LOAD, usesRoot = true)
        val file = dir.resolve("sub/a.prv").apply { parent.toFile().mkdirs() }.apply { writeText("zero") }
        val host = hostWith(WindowServices().apply { register(LivePreview::class.java, newLivePreview()) }, dir)

        // Created and given its host in one FX turn, as the editor area does; the root is the host's project folder.
        val view = fx { PreviewFileView(file, CoreHighlighters.json, preview).also { it.host = host } }
        robot.interact { container.children.setAll(view.node) }
        awaitPage(view, "zero")
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(listOf("zero"), preview.loaded)
    }

    @ParameterizedTest
    @EnumSource(LiveUpdate::class, names = ["MORPH", "SWAP", "RELOAD"])
    fun `without live updates an edit shows on save, built off the FX thread`(
        update: LiveUpdate,
        robot: FxRobot,
    ) {
        val preview = FakeLivePreview(update)
        val view = open(robot, preview, live = false)

        robot.edit(view, "one")
        // Nothing to wait for: the build that must not come would come after the 50 ms pause.
        Thread.sleep(300)
        assertEquals(listOf("zero"), preview.built)

        robot.interact { view.save() }
        awaitPage(view, "one")
        assertEquals(listOf("zero", "one"), preview.built)
        assertEquals(emptyList(), preview.loaded, "never the preview's own load")
        assertEquals(listOf(false, false), preview.buildsOnFx, "built off the FX thread")
        assertEquals(listOf(true, true), preview.preparesOnFx, "prepared on it")
    }

    @Test
    fun `a preview that updates on save only is not live`(robot: FxRobot) {
        val preview = FakeLivePreview(null)
        val view = open(robot, preview)

        robot.edit(view, "one")
        // Nothing to wait for: the load that must not come would come after the 50 ms pause.
        Thread.sleep(300)

        assertEquals(listOf("zero"), preview.loaded)
        assertEquals(emptyList(), preview.built)
        assertEquals("zero", view.page())
    }

    @Test
    fun `a preview that offers scripts is not followed while its scripts run, and turning them off shows the text`(
        robot: FxRobot,
    ) {
        val preview = FakeLivePreview(offersScripts = true)
        val view = open(robot, preview)
        robot.interact { view.confirmScripts = { true } }
        robot.interact { view.scripts.set(true) }
        awaitPage(view, "zero")

        robot.edit(view, "one")
        // Nothing marks that no update follows the debounce (50 ms): wait longer than it.
        Thread.sleep(400)
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals("zero", view.page())
        assertFalse("one" in preview.built)

        robot.interact { view.scripts.set(false) }
        awaitPage(view, "one")
    }

    @Test
    fun `the engine runs the page's scripts only once the switch is confirmed`(robot: FxRobot) {
        val view = open(robot, FakeLivePreview(offersScripts = true))

        fun enabled() = WaitForAsyncUtils.asyncFx<Boolean> { view.webView.engine.isJavaScriptEnabled }.get()
        assertFalse(enabled(), "off to start with")

        robot.interact { view.confirmScripts = { false } }
        robot.interact { view.scripts.set(true) }
        assertFalse(enabled(), "still off after the warning is refused")

        robot.interact { view.confirmScripts = { true } }
        robot.interact { view.scripts.set(true) }
        assertTrue(enabled(), "on once confirmed")
        robot.interact { view.scripts.set(false) }
        assertFalse(enabled(), "off again")
    }

    @Test
    fun `a preview without scripts is followed whatever the scripts toggle says`(robot: FxRobot) {
        val view = open(robot, FakeLivePreview())
        robot.interact { view.scripts.set(true) }

        robot.edit(view, "one")

        awaitPage(view, "one")
    }

    @Test
    fun `wiping the view wipes its preview`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview)

        robot.interact { view.wipe() }

        assertEquals(1, preview.wipes.get())
    }

    @Test
    fun `turning live updates on shows the editor's text at once, off the saved text`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview, live = false, floor = Duration.ofSeconds(30))

        robot.edit(view, "one")
        robot.interact { view.liveEnabled.set(true) }
        awaitPage(view, "one")

        robot.interact { view.liveEnabled.set(false) }
        awaitPage(view, "zero")
    }

    @Test
    fun `the view follows the window's live switch from the first host that has it, until disposed`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview, live = false)
        val shared = newLivePreview()
        val services = WindowServices().apply { register(LivePreview::class.java, shared) }

        robot.interact { view.host = null }
        assertFalse(view.liveEnabled.get(), "no host, no window switch")
        robot.interact { view.host = hostWith(services) }
        assertTrue(view.liveEnabled.get(), "on as the window's switch")
        robot.interact { shared.enabled.set(false) }
        assertFalse(view.liveEnabled.get(), "follows it")
        robot.interact { view.host = null }
        robot.interact { shared.enabled.set(true) }
        assertTrue(view.liveEnabled.get(), "also without a host")
        robot.interact { shared.enabled.set(false) }

        val later = newLivePreview()
        robot.interact { view.host = hostWith(WindowServices().apply { register(LivePreview::class.java, later) }) }
        robot.interact { later.enabled.set(true) }
        assertFalse(view.liveEnabled.get(), "not a later host's")

        robot.interact { view.dispose() }
        robot.interact { shared.enabled.set(true) }
        assertFalse(view.liveEnabled.get(), "not after dispose")
    }

    @Test
    fun `a disposed view follows no window's live switch`(robot: FxRobot) {
        val view = open(robot, FakeLivePreview(), live = false)
        val shared = newLivePreview()

        robot.interact {
            view.dispose()
            view.host = hostWith(WindowServices().apply { register(LivePreview::class.java, shared) })
        }

        assertFalse(view.liveEnabled.get())
    }

    private fun hostWith(
        services: WindowServices,
        project: Path? = null,
    ) = object : FileViewHost {
        override val projectFolder get() = project

        override fun openFile(file: Path) = false

        override fun openWebPage(uri: URI) {}

        override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
    }

    @Test
    fun `a disposed view drops the build it waits for`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview)
        val started = preview.hold("one")

        robot.edit(view, "one")
        assertTrue(started.await(10, TimeUnit.SECONDS))
        robot.interact { view.dispose() }
        release.countDown()
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { "one" in preview.built }
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(listOf("zero"), preview.shown)
    }

    @Test
    fun `a disposed view stops waiting for typing to pause`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview, floor = Duration.ofMillis(200))

        robot.edit(view, "one")
        robot.interact { view.dispose() }
        // Nothing to wait for: the build that must not come would come after the 200 ms pause.
        Thread.sleep(500)

        assertEquals(listOf("zero"), preview.built)
    }

    @Test
    fun `a stopped view drops the build it waits for`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview)
        val started = preview.hold("one")

        robot.edit(view, "one")
        assertTrue(started.await(10, TimeUnit.SECONDS))
        // The page goes elsewhere on its own: the view stops.
        val other = dir.resolve("other.html").apply { writeText("x") }
        robot.interact { view.webView.engine.load(other.toUri().toString()) }
        WaitForAsyncUtils.waitFor(
            10,
            TimeUnit.SECONDS,
        ) { fx { robot.lookup(".preview-notice").query<Node>().isVisible } }
        release.countDown()
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { "one" in preview.built }
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(listOf("zero"), preview.shown)
    }

    @Test
    fun `a stopped view asks the budget again when shown again`(robot: FxRobot) {
        val preview = FakeLivePreview()
        // RELOAD: 20 ms + 2.5 ms per 1000 characters: "zero" fits, 10 000 characters (45 ms) do not.
        val view = open(robot, preview, floor = Duration.ofMillis(200), limit = Duration.ofMillis(30))
        val large = "x".repeat(10_000)

        robot.edit(view, large)
        // The page goes elsewhere on its own before typing pauses: the view stops.
        val other = dir.resolve("other.html").apply { writeText("x") }
        robot.interact { view.webView.engine.load(other.toUri().toString()) }
        WaitForAsyncUtils.waitFor(
            10,
            TimeUnit.SECONDS,
        ) { fx { robot.lookup(".preview-notice").query<Node>().isVisible } }
        // Nothing to wait for: the pause that must not end would end after 200 ms.
        Thread.sleep(500)
        assertFalse(fx { view.liveBlocked.get() }, "no pause ended while stopped")

        robot.interact { robot.lookup(".preview-notice .button").queryButton().fire() }
        awaitPage(view, "zero")
        WaitForAsyncUtils.waitForFxEvents()

        assertTrue(fx { view.liveBlocked.get() }, "too large for live updates")
        assertFalse(large in preview.built, "the large text never built")
    }

    @Test
    fun `a wiped view that is not confidential scrubs the parser caches too`(robot: FxRobot) {
        val preview = FakeLivePreview(null)
        val view = open(robot, preview, text = "zero SCRUB-MARKER")

        robot.interact { view.wipe() }

        assertTrue(fx { parserCacheContents() }.none { "SCRUB-MARKER" in it }, "the FX thread's")
        val caches = previewBuildThread.submit<List<String>> { parserCacheContents() }.get(10, TimeUnit.SECONDS)
        assertTrue(caches.none { "SCRUB-MARKER" in it }, "the build thread's")
    }

    @Test
    fun `a wiped view drops its builds and scrubs the build thread's parser caches`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val file = dir.resolve("a.prv")
        val confidential =
            object : FileContent {
                override fun read(): ByteArray = Files.readAllBytes(file)

                override fun write(bytes: ByteArray) {
                    Files.write(file, bytes)
                }

                override val confidential get() = true
            }
        val view = open(robot, preview, text = "zero SCRUB-MARKER", content = confidential)
        robot.edit(view, "!bad SCRUB-MARKER")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.problemNotice() != null }
        val started = preview.hold("one SCRUB-MARKER")

        robot.edit(view, "one SCRUB-MARKER")
        assertTrue(started.await(10, TimeUnit.SECONDS))
        robot.interact { view.wipe() }
        release.countDown()
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { "one SCRUB-MARKER" in preview.built }
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(listOf("zero SCRUB-MARKER"), preview.shown)
        assertEquals(null, fx { view.shownText })
        assertEquals(null, view.problemNotice(), "the parser's message gone")
        val caches = previewBuildThread.submit<List<String>> { parserCacheContents() }.get(10, TimeUnit.SECONDS)
        assertTrue(caches.none { "SCRUB-MARKER" in it })
    }

    @Test
    fun `a build that fails stops the preview, which shows the editor's text when shown again`(robot: FxRobot) {
        val preview = FakeLivePreview()
        preview.beforeBuild = { if (it == "boom") throw IllegalStateException("boom") }
        val view = open(robot, preview)
        robot.edit(view, "!bad")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.problemNotice() != null }

        robot.edit(view, "boom")
        WaitForAsyncUtils.waitFor(
            10,
            TimeUnit.SECONDS,
        ) { fx { robot.lookup(".preview-notice").query<Node>().isVisible } }
        assertEquals("The preview could not be shown: boom", fx { view.notice.text })
        assertEquals(null, fx { view.shownText }, "a blank page")
        assertEquals(null, view.problemNotice(), "no notice over a blank page")
        robot.interact {
            view.copyFormatted!!.button.fire()
            view.export!!.export(preview.exports.single())
        }
        assertEquals(listOf("zero"), preview.formattedTexts, "Copy Formatted takes the saved text while none shows")
        assertEquals(listOf("zero"), preview.exported, "so does Export")

        robot.edit(view, "!after")
        // Nothing to wait for: the build that must not come would come after the 50 ms pause.
        Thread.sleep(300)
        assertFalse("!after" in preview.built, "no live updates while stopped")

        robot.interact { robot.lookup(".preview-notice .button").queryButton().fire() }
        awaitPage(view, "bad: !after")
        assertEquals(null, view.problemNotice(), "no valid page to keep")
    }

    @Test
    fun `the page is current while it shows the editor's text, saved or not`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview)
        assertEquals("zero", fx { view.shownText })
        assertTrue(fx { view.pageIsCurrent() })

        robot.interact {
            view.source.replaceText("one")
            assertFalse(view.pageIsCurrent(), "until the page shows the edit")
        }
        awaitPage(view, "one")

        assertEquals("one", fx { view.shownText })
        assertTrue(fx { view.dirty.get() && view.pageIsCurrent() })
    }

    @Test
    fun `a double-click on a current page jumps to the clicked character, unsaved or not`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview, text = "zeroabcd", live = false)
        robot.edit(view, "zeroabcdX")
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        robot.interact { view.clickAt(100.0, 40.0) }
        assertEquals(0, fx { view.sourceArea.caretPosition }, "the line's start while the page is the saved text")

        robot.interact { view.liveEnabled.set(true) }
        awaitPage(view, "zeroabcdX")
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        val offset =
            fx { view.webView.engine.executeScript("JSON.parse(sluide.sourceAt(100, 40)).o") as Number }.toInt()
        robot.interact { view.clickAt(100.0, 40.0) }

        assertTrue(offset > 0, "a character after the line's start: $offset")
        assertEquals(offset, fx { view.sourceArea.caretPosition })
    }

    @Test
    fun `the source's highlight is marked in a current page, unsaved or not`(robot: FxRobot) {
        val preview = FakeLivePreview(mirrorsHighlights = true)
        val view = open(robot, preview, live = false)
        val editors = mutableListOf<ExtensibleCodeEditor>()
        robot.interact { view.host = extending(editors) }
        robot.edit(view, "abcdefgh")
        robot.interact { editors.single().overlay("read-aloud", listOf(StyledRange(2, 5, "speech-word"))) }
        assertEquals(null, view.marked(), "not on the saved text's page")

        robot.interact { view.liveEnabled.set(true) }
        awaitPage(view, "abcdefgh")

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.marked() == "cde" }
    }

    /** The text marked as the spoken word in the page, or null. */
    private fun PreviewFileView.marked(): Any? =
        fx {
            webView.engine.executeScript(
                "(function () { var h = CSS.highlights.get('mark-speech-word'), text = null;" +
                    " if (h) h.forEach(function (r) { text = r.toString(); }); return text; })()",
            )
        }

    /** A host whose window has code editor extensions that collect the editors they extend into [editors]. */
    private fun extending(editors: MutableList<ExtensibleCodeEditor>) =
        hostWith(
            WindowServices().apply {
                register(
                    CodeEditorExtensions::class.java,
                    CodeEditorExtensions().apply {
                        add {
                            editors += it
                            null
                        }
                    },
                )
            },
        )

    @Test
    fun `Copy Formatted and the exports take the text the page shows`(robot: FxRobot) {
        val preview = FakeLivePreview()
        val view = open(robot, preview)
        robot.edit(view, "one")
        awaitPage(view, "one")
        robot.edit(view, "!bad")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.problemNotice() != null }

        robot.interact {
            view.copyFormatted!!.button.fire()
            view.export!!.export(preview.exports.single())
        }

        assertEquals(listOf("one"), preview.formattedTexts)
        assertEquals(listOf("one"), preview.exported)
        assertEquals(listOf<Any?>(container.scene.window), preview.exportOwners, "the view's window owns its dialogs")
    }

    @Test
    fun `a preview that loads by itself gets the editor's text and reports its problems`(robot: FxRobot) {
        val preview = FakeLivePreview(LiveUpdate.LOAD)
        val view = open(robot, preview)

        robot.edit(view, "one")
        awaitPage(view, "one")
        assertEquals(listOf("zero", "one"), preview.loaded)
        assertEquals(emptyList(), preview.built)
        assertEquals("one", fx { view.shownText })

        robot.interact { preview.report!!("broken") }
        assertEquals("Showing the last valid text — broken", view.problemNotice())
        robot.interact { preview.report!!(null) }
        assertEquals(null, view.problemNotice())
    }
}
