package dev.sluide.editors.mermaid

import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.mermaidrendering.MermaidPreview
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.textediting.CommentSyntax
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.control.Label
import javafx.scene.layout.StackPane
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
import kotlin.test.assertTrue

/**
 * Mermaid files updated live (ADR 0209): the body is swapped and `mermaid.js` draws the new diagram; a text that does
 * not parse keeps the last diagram and shows the notice. Needs a display (`uiTest`).
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MermaidLiveUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun PreviewFileView.script(code: String): Any? = fx { webView.engine.executeScript(code) }

    private fun PreviewFileView.awaitTrue(condition: String) =
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { script(condition) == true }

    /** The notice above the page, null while hidden; waits up to 5 s for it to be [shown] (or not). */
    private fun PreviewFileView.notice(shown: Boolean): String? {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (true) {
            val text =
                fx {
                    val banner = node.lookup(".preview-problem")
                    if (banner?.isVisible == true) (banner.lookup(".label") as Label).text else null
                }
            if ((text != null) == shown || System.nanoTime() > deadline) return text
            Thread.sleep(50) // polling for the notice; the deadline ends it
        }
    }

    private val svgText =
        "(function () { var s = document.querySelector('pre.mermaid svg'); return s ? s.textContent : ''; })()"

    private fun PreviewFileView.svgHas(label: String) = awaitTrue("$svgText.indexOf('$label') >= 0")

    private fun PreviewFileView.source() = "document.querySelector('pre.mermaid').getAttribute('data-source')"

    /** A view of [text] whose preview follows the editor after a short pause; its page marked with `window.marker`. */
    private fun openLive(
        robot: FxRobot,
        text: String,
        preview: Preview = MermaidPreview,
        host: FileViewHost? = null,
    ): PreviewFileView {
        val file = dir.resolve("flow.mmd").apply { writeText(text) }
        val view =
            fx {
                PreviewFileView(
                    file,
                    checkNotNull(TestHighlighters.registry.forLanguage("mermaid")),
                    preview,
                    CommentSyntax.MERMAID,
                    liveFloor = Duration.ofMillis(50),
                ).also { it.host = host }
            }
        robot.interact {
            container.children.setAll(view.node)
            view.liveEnabled.set(true)
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED && view.pageIsCurrent() }
        }
        view.awaitTrue("document.querySelector('pre.mermaid.error, pre.mermaid svg') !== null")
        view.script("window.marker = 1")
        return view
    }

    private fun PreviewFileView.edit(
        robot: FxRobot,
        text: String,
    ) = robot.interact { source.replaceText(text) }

    @Test
    fun `an edit swaps the page in place and the new diagram is drawn`(robot: FxRobot) {
        val view = openLive(robot, "flowchart LR\n  A --> B\n")

        view.edit(robot, "flowchart LR\n  A --> Newnode\n")

        view.svgHas("Newnode")
        assertEquals(1, view.script("window.marker"), "swapped, not loaded again")
        assertEquals(1, (view.script("document.querySelectorAll('pre.mermaid svg').length") as Number).toInt())
    }

    @Test
    fun `a text that does not parse keeps the last diagram with a notice, a valid one hides it`(robot: FxRobot) {
        val view = openLive(robot, "flowchart LR\n  A --> B\n")

        view.edit(robot, "flowchart LR\n  A -->\n")

        val notice = view.notice(shown = true)
        assertTrue(notice?.startsWith("Showing the last valid text — ") == true, notice)
        assertTrue("Parse error" in notice!!, notice)
        assertTrue((view.script(svgText) as String).contains("B"), "the last diagram stays")
        assertEquals(false, view.script("document.querySelector('pre.mermaid').classList.contains('error')"))
        assertEquals("flowchart LR\n  A --> B\n", view.script(view.source()))
        assertEquals(1, view.script("window.marker"))
        assertEquals(false, fx { view.pageIsCurrent() }, "the page shows the last valid text")
        assertEquals("flowchart LR\n  A --> B\n", fx { view.shownText })

        view.edit(robot, "flowchart LR\n  A --> C\n")

        view.svgHas("C")
        assertNull(view.notice(shown = false))
        assertEquals(true, fx { view.pageIsCurrent() })
    }

    @Test
    fun `a file that opens invalid shows the error in the page, without the notice`(robot: FxRobot) {
        val view = openLive(robot, "flowchart LR\n  A -->\n")
        view.awaitTrue("document.querySelector('pre.mermaid.error') !== null")

        view.edit(robot, "flowchart LR\n  A --> B -->\n")

        assertNull(view.notice(shown = true), "no valid diagram to keep")
        view.awaitTrue("${view.source()} === 'flowchart LR\\n  A --> B -->\\n'")
        view.awaitTrue("document.querySelector('pre.mermaid.error') !== null")

        view.edit(robot, "flowchart LR\n  A --> C\n")

        view.svgHas("C")
        assertNull(view.notice(shown = false))
    }

    @Test
    fun `a linked node of a diagram drawn after a swap still goes to its source`(robot: FxRobot) {
        val opened = CopyOnWriteArrayList<String>()
        val host =
            object : FileViewHost {
                override fun openFile(file: Path) = false

                override fun openWebPage(uri: URI) {}
            }
        val linked =
            object : Preview by MermaidPreview {
                override fun build(
                    text: String,
                    file: Path,
                    dark: Boolean,
                    root: Path,
                    state: Any?,
                ): BuiltPage = MermaidPreview.built(text, dark, null, setOf("A"))

                override fun openNode(
                    id: String,
                    host: FileViewHost,
                ) {
                    opened += id
                }
            }
        val view = openLive(robot, "flowchart LR\n  A --> B\n", linked, host)

        view.edit(robot, "flowchart LR\n  A --> Newnode\n")
        view.svgHas("Newnode")
        view.awaitTrue("document.querySelector('[data-node-link=\"A\"]') !== null")
        view.script(
            "document.querySelector('[data-node-link=\"A\"] .nodeLabel')" +
                ".dispatchEvent(new MouseEvent('click', { bubbles: true }))",
        )
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(listOf("A"), opened.toList())
        assertEquals(1, view.script("window.marker"))
    }

    @Test
    fun `a zoomed page keeps its scroll position across a swap`(robot: FxRobot) {
        val chain = { last: String ->
            "flowchart TD\n" + (1..24).joinToString("\n") { "  S$it --> S${it + 1}" } + "\n  S25[$last]\n"
        }
        val view = openLive(robot, chain("End"))
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        view.awaitTrue("document.querySelector('pre.mermaid svg') !== null")
        view.script("sluide.setZoom(1)")
        view.awaitTrue("document.documentElement.scrollHeight > window.innerHeight + 600")
        view.script("window.scrollTo(0, 600)")
        view.awaitTrue("window.scrollY === 600")

        view.edit(robot, chain("Finish"))

        view.svgHas("Finish")
        assertEquals(1, view.script("window.marker"))
        assertEquals(600, (view.script("window.scrollY") as Number).toInt())
    }
}
