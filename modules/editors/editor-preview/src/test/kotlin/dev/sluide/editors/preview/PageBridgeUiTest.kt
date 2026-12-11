package dev.sluide.editors.preview

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.FileViewHost
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.control.Label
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
import java.net.URI
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * What a page's script tells the view through `sluideBridge` (`PageBridge`): link and node clicks, the zoom, and the
 * problem of an in-place update that the script took back (ADR 0209). Needs a display: the bridge is WebKit's.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PageBridgeUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private val nodes = CopyOnWriteArrayList<String>()
    private val pages = CopyOnWriteArrayList<URI>()

    private val host =
        object : FileViewHost {
            override fun openFile(file: Path) = false

            override fun openWebPage(uri: URI) {
                pages += uri
            }
        }

    private fun PreviewFileView.script(code: String): Any? = fx { webView.engine.executeScript(code) }

    private fun PreviewFileView.page() = script("(document.getElementById('text') || { title: null }).title")

    /** A live SWAP view of `zero` whose preview records node clicks; its page loaded. */
    private fun open(
        robot: FxRobot,
        zooms: Boolean = false,
        withHost: Boolean = true,
    ): PreviewFileView {
        val fake = FakeLivePreview(liveUpdate = LiveUpdate.SWAP, zooms = zooms)
        val preview =
            object : Preview by fake {
                override fun openNode(
                    id: String,
                    host: FileViewHost,
                ) {
                    nodes += id
                }
            }
        val file = dir.resolve("a.prv").apply { writeText("zero") }
        val view =
            fx {
                PreviewFileView(file, CoreHighlighters.json, preview, liveFloor = Duration.ofMillis(50)).also {
                    if (withHost) it.host = host
                }
            }
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(PreviewMode.PREVIEW)
            view.liveEnabled.set(true)
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.page() == "zero" }
        return view
    }

    private fun PreviewFileView.notice(): String? =
        fx {
            val banner = node.lookup(".preview-problem")
            if (banner?.isVisible == true) (banner.lookup(".label") as Label).text else null
        }

    /** Swaps the page to the text `one` in place, so that `zero` is the text before the update. */
    private fun FxRobot.update(view: PreviewFileView) {
        interact { view.source.replaceText("one") }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.page() == "one" && fx { view.pageIsCurrent() } }
    }

    @Test
    fun `a problem the page reports shows the notice and the text before the last update again`(robot: FxRobot) {
        val view = open(robot)
        robot.update(view)

        view.script("sluideBridge.problem('boom')")

        assertEquals("Showing the last valid text — boom", view.notice())
        assertEquals("zero", fx { view.shownText })
    }

    @Test
    fun `a wiped view keeps no text for a problem that arrives after it`(robot: FxRobot) {
        val view = open(robot)
        robot.update(view)

        // A script of the old page that still holds the bridge when the wipe comes.
        val bridge = fx { view.webView.engine.executeScript("sluideBridge") as PageBridge }
        fx {
            view.wipe()
            bridge.problem("late")
        }

        assertNull(fx { view.shownText })
        assertNull(view.notice())
    }

    @Test
    fun `a stopped view shows no problem notice for a problem that arrives after it`(robot: FxRobot) {
        val view = open(robot)
        robot.update(view)
        val bridge = fx { view.webView.engine.executeScript("sluideBridge") as PageBridge }
        // The page goes elsewhere on its own: the view stops.
        val other = dir.resolve("other.html").apply { writeText("x") }
        robot.interact { view.webView.engine.load(other.toUri().toString()) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { view.node.lookup(".preview-notice")?.isVisible == true }
        }

        fx { bridge.problem("late") }

        assertNull(view.notice())
    }

    @Test
    fun `a node click of the page goes to the preview, a link click to the host`(robot: FxRobot) {
        val view = open(robot)

        view.script("sluideBridge.openNode('n1')")
        view.script("sluideBridge.open('https://example.org/x')")

        assertEquals(listOf("n1"), nodes.toList())
        assertEquals(listOf(URI("https://example.org/x")), pages.toList())
    }

    @Test
    fun `a node click of a page whose view has no host goes nowhere`(robot: FxRobot) {
        val view = open(robot, withHost = false)

        view.script("sluideBridge.openNode('n1')")

        assertEquals(emptyList(), nodes.toList())
    }

    @Test
    fun `a zoom the page reports shows in the zoom controls`(robot: FxRobot) {
        val view = open(robot, zooms = true)

        view.script("sluideBridge.zoomed(2.0, false)")

        assertEquals("200%", fx { view.zoom.level.text })
    }

    @Test
    fun `a page without our script gets no bridge`(robot: FxRobot) {
        // A page of the user's own, as an HTML preview with scripts allowed shows it.
        val preview =
            object : Preview {
                override fun load(
                    engine: WebEngine,
                    file: Path,
                    text: String,
                    dark: Boolean,
                    root: Path,
                ) = engine.loadPage("<h1 id=\"own\">Own</h1>")

                override val hasOwnScript get() = false
            }
        val file = dir.resolve("a.html").apply { writeText("own") }
        val view = fx { PreviewFileView(file, CoreHighlighters.json, preview).also { it.host = host } }
        robot.interact { container.children.setAll(view.node) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            view.script("document.getElementById('own') ? 'shown' : 'none'") == "shown" &&
                fx { view.webView.engine.loadWorker.state } == Worker.State.SUCCEEDED
        }
        // The view's work after the load is done once the events queued with it have run.
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals("undefined", view.script("typeof window.sluideBridge"))
    }
}
