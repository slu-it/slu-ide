package dev.sluide.editors.markdown

import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FenceSession
import dev.sluide.editors.preview.PageAsset
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.clickAt
import dev.sluide.editors.preview.loadPage
import dev.sluide.editors.preview.sourceArea
import dev.sluide.textediting.CommentSyntax
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import javafx.stage.Stage
import netscape.javascript.JSObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Markdown preview updated in place (`sluide.morph`, ADR 0209) in a real WebView: `math.js` keeps typeset formulas
 * whose source stays and typesets the new ones. Needs a display (`uiTest`).
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MarkdownLiveUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 600.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun WebView.script(code: String): Any? = fx { engine.executeScript(code) }

    private fun page(markdown: String) = MarkdownRenderer.render(markdown, dir, TestHighlighters.lookup)

    /** The page of [markdown] in a WebView, loaded. */
    private fun showPage(
        robot: FxRobot,
        markdown: String,
    ): WebView {
        val web = fx { WebView() }
        robot.interact {
            container.children.setAll(web)
            web.engine.loadPage(page(markdown))
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { web.engine.loadWorker.state == Worker.State.SUCCEEDED }
        }
        return web
    }

    /** Morphs the page into that of [markdown], as a live update does. */
    private fun WebView.morph(markdown: String) {
        val body = Jsoup.parse(page(markdown)).body().html()
        fx { (engine.executeScript("window.sluide") as JSObject).call("morph", body) }
    }

    @Test
    fun `a typeset formula stays while its source does, with its new line, and is typeset again when it changes`(
        robot: FxRobot,
    ) {
        val web = showPage(robot, "One\n\n\$\$\nx^2\n\$\$\n")
        web.script("window.typeset = document.querySelector('.math .katex')")

        web.morph("One\nmore\n\n\$\$\nx^2\n\$\$\n")

        assertEquals(true, web.script("window.typeset === document.querySelector('.math .katex')"))
        assertEquals("3", web.script("document.querySelector('.math').getAttribute('data-line')"))

        web.morph("One\nmore\n\n\$\$\nx^3\n\$\$\n")

        assertEquals(
            "x^3",
            web.script("var a = document.querySelector('.math annotation'); a ? a.textContent : null"),
        )
        assertEquals(false, web.script("window.typeset === document.querySelector('.math .katex')"))
    }

    @Test
    fun `a new inline formula is typeset`(robot: FxRobot) {
        val web = showPage(robot, "One \$a\$\n")

        web.morph("One \$a\$ and \$b\$\n")

        assertEquals(2, (web.script("document.querySelectorAll('.math .katex').length") as Number).toInt())
    }

    /**
     * A view of [markdown] whose preview follows the editor's text after a short pause, its fences drawn by [fences];
     * its page marked with `window.marker`, which a page loaded anew lacks.
     */
    private fun openLive(
        robot: FxRobot,
        markdown: String,
        fences: FenceRenderers = TestFences.registry,
    ): PreviewFileView {
        val file = dir.resolve("README.md").apply { writeText(markdown) }
        val view =
            fx {
                PreviewFileView(
                    file,
                    checkNotNull(TestHighlighters.registry.forLanguage("markdown")),
                    MarkdownPreview(fences, TestHighlighters.lookup),
                    CommentSyntax.XML,
                    liveFloor = Duration.ofMillis(50),
                )
            }
        robot.interact {
            container.children.setAll(view.node)
            view.liveEnabled.set(true)
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED && view.pageIsCurrent() }
        }
        WaitForAsyncUtils.waitForFxEvents()
        view.webView.script("window.marker = 1")
        return view
    }

    /** Waits until the page shows the editor's text. */
    private fun PreviewFileView.awaitCurrent() {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { pageIsCurrent() } }
        WaitForAsyncUtils.waitForFxEvents()
    }

    @Test
    fun `an edit updates the page in place, a formula below it stays typeset and a double-click there finds the source`(
        robot: FxRobot,
    ) {
        val view = openLive(robot, "Intro\n\n\$\$\nx^2\n\$\$\n\nalpha beta gamma\n")
        view.webView.script("window.typeset = document.querySelector('.math .katex')")

        robot.interact { view.source.replaceText("Intro\nmore\n\n\$\$\nx^2\n\$\$\n\nalpha beta gamma\n") }
        view.awaitCurrent()

        assertEquals(1, view.webView.script("window.marker"), "updated in place")
        assertEquals(true, view.webView.script("window.typeset === document.querySelector('.math .katex')"))
        assertEquals("3", view.webView.script("document.querySelector('.math').getAttribute('data-line')"))
        assertTrue(fx { view.dirty.get() })

        // The page's offsets are the unsaved text's.
        val point =
            view.webView
                .script(
                    """
                    (function () {
                        var text = document.querySelector('p[data-line="7"] span[data-o]').firstChild;
                        var range = document.createRange();
                        range.setStart(text, text.data.indexOf('beta'));
                        range.setEnd(text, text.data.indexOf('beta') + 4);
                        var box = range.getBoundingClientRect();
                        return (box.left + box.width / 2) + ',' + (box.top + box.height / 2);
                    })()
                    """.trimIndent(),
                ).toString()
                .split(',')
                .map { it.toDouble() }
        fx { view.clickAt(point[0], point[1]) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.sourceArea.isFocused } }
        val beta = fx { view.source.text }.indexOf("beta")
        assertTrue(fx { view.sourceArea.caretPosition } in beta + 1..beta + 3)
    }

    @Test
    fun `a fence's drawing that arrives later updates the page in place`(robot: FxRobot) {
        val later = LaterFenceRenderer()
        val view = openLive(robot, "Before\n\n```later\nA\n```\n", FenceRenderers(listOf(later)))
        assertEquals("drawing A", view.webView.script("document.querySelector('p.later').textContent"))

        later.drawn = true
        robot.interact { later.rerenders.forEach { it() } }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            view.webView.script("document.querySelector('p.later').textContent") == "drawn A"
        }
        assertEquals(1, view.webView.script("window.marker"), "updated in place")
    }

    /**
     * Draws ` ```later ` fences as a `p.later` that says "drawing" until [drawn] is set; then the view must render
     * again ([rerenders], on the FX thread), as when a PlantUML drawing arrives.
     */
    private class LaterFenceRenderer : FenceRenderer {
        @Volatile
        var drawn = false

        val rerenders = mutableListOf<() -> Unit>()

        override val languages = setOf("later")

        override fun session(
            rerender: () -> Unit,
            runLater: (Runnable) -> Unit,
        ): FenceSession {
            rerenders += rerender
            return object : FenceSession {
                override fun placeholder(block: FenceBlock) = "<div class=\"later\">${block.code.trim()}</div>"

                override fun insert(page: Element): List<String> {
                    for (placeholder in page.select("div.later")) {
                        val state = if (drawn) "drawn" else "drawing"
                        placeholder.replaceWith(Element("p").addClass("later").text("$state ${placeholder.text()}"))
                    }
                    return emptyList()
                }

                override fun assets() = emptyList<PageAsset>()

                override fun drawAll(page: Element) = insert(page)

                override fun close() {}
            }
        }
    }
}
