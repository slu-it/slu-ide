package dev.sluide.editors.mermaidrendering

import dev.sluide.editors.preview.PreviewPage
import dev.sluide.editors.preview.loadPage
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import javafx.stage.Stage
import netscape.javascript.JSObject
import org.jsoup.nodes.Element
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `mermaid.js` after an in-place update of its page (`sluide.morph`, ADR 0209), in a real WebView with the bundled
 * Mermaid: drawn diagrams are marked with their source, only new ones are drawn. Needs a display (`uiTest`).
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MermaidScriptUiTest {
    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 600.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun WebView.script(code: String): Any? = fx { engine.executeScript(code) }

    /** A paragraph [text] and a diagram of each of [sources] (`pre.mermaid` as fences give them), on line 2, 4, … */
    private fun body(
        text: String,
        vararg sources: String,
        links: String? = null,
    ): Element {
        val body = Element("body")
        body.appendElement("p").attr("data-line", "0").text(text)
        sources.forEachIndexed { i, source ->
            val pre =
                body
                    .appendElement("pre")
                    .addClass("mermaid")
                    .attr("data-source", source)
                    .attr("data-line", (2 * i + 2).toString())
                    .text(source)
            if (links != null) pre.attr("data-node-links", links)
        }
        return body
    }

    /** A page of [body] in a WebView, its diagrams drawn; Mermaid's runs counted in `window.runs` (diagrams). */
    private fun show(
        robot: FxRobot,
        body: Element,
    ): WebView {
        val web = fx { WebView() }
        robot.interact {
            container.children.setAll(web)
            web.engine.loadPage(PreviewPage.render(body, false, MermaidAssets.all))
        }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { web.engine.loadWorker.state == Worker.State.SUCCEEDED }
        }
        web.awaitDrawn(body.select("pre.mermaid").size)
        web.script(
            // A drawing waits for window.gate (a promise) if there is one.
            "window.runs = 0; window.gate = null; var run = mermaid.run;" +
                " mermaid.run = function (options) { window.runs += options.nodes.length; var args = arguments;" +
                " return (window.gate || Promise.resolve()).then(function () { return run.apply(mermaid, args); }); };",
        )
        return web
    }

    private fun WebView.awaitDrawn(count: Int) =
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            (script("document.querySelectorAll('pre.mermaid svg').length") as Number).toInt() == count
        }

    private fun WebView.morph(body: Element) =
        fx {
            (engine.executeScript("window.sluide") as JSObject).call("morph", body.html())
        }

    /** The text of the first drawing, empty while there is none. */
    private fun WebView.drawnText() =
        script("var svg = document.querySelector('pre.mermaid svg'); svg ? svg.textContent : ''") as String

    private fun WebView.runs() = (script("window.runs") as Number).toInt()

    @Test
    fun `a drawn diagram stays when the text around it changes, with its new line`(robot: FxRobot) {
        val web = show(robot, body("One", "graph LR\n  A --> B\n"))
        web.script("window.drawing = document.querySelector('pre.mermaid svg')")

        val next = body("Two", "graph LR\n  A --> B\n")
        next.selectFirst("pre.mermaid")!!.attr("data-line", "5")
        web.morph(next)
        WaitForAsyncUtils.waitForFxEvents()

        assertEquals(true, web.script("window.drawing === document.querySelector('pre.mermaid svg')"))
        assertEquals("5", web.script("document.querySelector('pre.mermaid').getAttribute('data-line')"))
        assertEquals(0, web.runs())
    }

    @Test
    fun `a diagram whose source changed is drawn again`(robot: FxRobot) {
        val web = show(robot, body("One", "graph LR\n  A --> B\n"))
        web.script("window.drawing = document.querySelector('pre.mermaid svg')")

        web.morph(body("One", "graph LR\n  A --> Changed\n"))

        web.awaitDrawn(1)
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            web.drawnText().contains("Changed")
        }
        assertEquals(false, web.script("window.drawing === document.querySelector('pre.mermaid svg')"))
        assertEquals(
            "graph LR\n  A --> Changed\n",
            web.script("document.querySelector('pre.mermaid').getAttribute('data-drawn')"),
        )
    }

    @Test
    fun `a diagram drawn before is taken from the cache, not drawn by Mermaid again`(robot: FxRobot) {
        val web = show(robot, body("One", "graph LR\n  A --> B\n"))

        // Replaced (another source), then back: the old drawing comes from the cache.
        web.morph(body("One", "graph LR\n  A --> C\n"))
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            web.drawnText().contains("C")
        }
        web.morph(body("One", "graph LR\n  A --> B\n"))
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            web.drawnText().contains("B")
        }

        assertEquals(1, web.runs(), "only A --> C was drawn by Mermaid")
        assertEquals("true", web.script("document.querySelector('pre.mermaid').getAttribute('data-processed')"))
    }

    @Test
    fun `a drawing still in the page is not taken from the cache, so that ids stay unique`(robot: FxRobot) {
        val source = "graph LR\n  A --> B\n"
        val web = show(robot, body("One", source, source))

        // A block above: the first diagram is replaced, the second kept, a third (the second moved down) is new.
        val next = body("One", source, source)
        next.prependElement("h1").text("Title")
        web.morph(next)
        web.awaitDrawn(2)
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { web.runs() == 1 }

        assertEquals(
            true,
            web.script(
                "var ids = Array.prototype.map.call(document.querySelectorAll('[id]')," +
                    " function (e) { return e.id; }); ids.length === new Set(ids).size",
            ),
        )
    }

    @Test
    fun `a drawing made in the other colour scheme is not taken from the cache`(robot: FxRobot) {
        val first = "graph LR\n  A --> B\n"
        val web = show(robot, body("One", first))

        web.morph(body("One", "graph LR\n  X --> Y\n"))
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { web.drawnText().contains("X") }
        web.script("sluide.setDark(true)")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { web.runs() == 2 && web.drawnText().contains("X") }
        web.morph(body("One", first))
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { web.drawnText().contains("A") }

        assertEquals(3, web.runs(), "A drawn again, in the dark scheme")
    }

    @Test
    fun `updates while a drawing runs draw a new diagram once`(robot: FxRobot) {
        val (one, two, three) = listOf("graph LR\n  A --> B\n", "graph LR\n  C --> D\n", "graph LR\n  E --> F\n")
        val web = show(robot, body("One"))
        web.script("window.gate = new Promise(function (resolve) { window.release = resolve; })")

        // The drawing of one waits; two comes with an update, which a second update finds not drawn yet.
        web.morph(body("One", one))
        web.morph(body("One", one, two))
        web.morph(body("Two", one, two))
        web.script("window.release()")
        web.awaitDrawn(2)
        // The drawings are made one after the other: once three is drawn, so is everything asked for before it.
        web.morph(body("Two", one, two, three))
        web.awaitDrawn(3)

        assertEquals(3, web.runs(), "each diagram drawn once")
    }

    @Test
    fun `a drawing that fails does not keep later ones from being drawn`(robot: FxRobot) {
        val web = show(robot, body("One"))
        web.recordChanges()
        // The step after the next drawing throws, once.
        web.script(
            "var zoom = sluide.applyZoom;" +
                " sluide.applyZoom = function () { sluide.applyZoom = zoom; throw new Error('broken'); };",
        )

        web.morph(body("One", "graph LR\n  A --> B\n"))
        web.awaitDrawn(1)
        // A run that broke off is told to the page's figures as well.
        web.awaitChanges("1")
        web.morph(body("One", "graph LR\n  A --> B\n", "graph LR\n  C --> D\n"))

        web.awaitDrawn(2)
    }

    private fun WebView.swap(body: Element) =
        fx {
            (engine.executeScript("window.sluide") as JSObject).call("swap", body.html())
        }

    /** A page's body of one diagram of a Mermaid file ([source], with data-errors). */
    private fun file(source: String): Element =
        body("", source).also { it.selectFirst("pre.mermaid")!!.attr("data-errors", "") }

    @Test
    fun `an invalid text brings the old diagram back only while its own diagram is still the page's`(robot: FxRobot) {
        val web = show(robot, file("graph LR\n  A --> B\n"))
        // Mermaid's parse takes 400 ms; the bridge records what the page reports.
        web.script(
            "window.problems = []; window.parsing = [];" +
                " window.sluideBridge = { problem: function (m) { window.problems.push(m); } };" +
                " var parse = mermaid.parse; mermaid.parse = function (s) { window.parsing.push(s);" +
                " return new Promise(function (r) { setTimeout(r, 400); })" +
                ".then(function () { return parse.call(mermaid, s); }); };",
        )

        web.swap(file("graph LR\n  A -->\n"))
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { web.script("window.parsing.length") == 1 }
        // Its parse is running when the newer text replaces the page.
        web.swap(file("graph LR\n  A --> Newer\n"))

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            web.script("window.problems.length > 0") == true || web.drawnText().contains("Newer")
        }
        assertEquals(0, web.script("window.problems.length"), "nothing to report for a page that was replaced")
        assertEquals(true, web.drawnText().contains("Newer"))
    }

    /** Records each `sluide.figuresChanged` in `window.changes`: the finished drawings in the page at that moment. */
    private fun WebView.recordChanges() =
        script(
            "window.changes = []; sluide.figuresChanged = function () {" +
                " window.changes.push(document.querySelectorAll('pre.mermaid > svg').length); };",
        )

    private fun WebView.awaitChanges(changes: String) =
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { script("window.changes.join()") == changes }

    @Test
    fun `each finished drawing is told to the page's figures, also one that failed`(robot: FxRobot) {
        val web = show(robot, body("One"))
        web.recordChanges()

        web.morph(body("One", "graph LR\n  A --> B\n"))
        web.awaitChanges("1")
        // One that does not parse, beside the one drawn.
        web.morph(body("One", "graph LR\n  A --> B\n", "graph LR\n  A -->\n"))
        web.awaitChanges("1,1")
        web.script("sluide.setDark(true)")
        web.awaitChanges("1,1,1")
    }

    @Test
    fun `an old diagram brought back is told to the page's figures`(robot: FxRobot) {
        val web = show(robot, file("graph LR\n  A --> B\n"))
        web.recordChanges()

        web.swap(file("graph LR\n  A -->\n"))

        web.awaitChanges("1")
    }

    @Test
    fun `an update without a new diagram is no change of the figures`(robot: FxRobot) {
        val web = show(robot, body("One"))
        web.recordChanges()

        web.morph(body("Two"))
        // Its (empty) drawing has ended once the next one has.
        web.script("sluide.renderDiagrams().then(function () { window.ended = true; })")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { web.script("window.ended") == true }

        assertEquals("", web.script("window.changes.join()"))
    }

    @Test
    fun `a page without the figures' script draws without an error`(robot: FxRobot) {
        val web = show(robot, body("One"))
        web.script("window.errors = []; console.error = function (message) { window.errors.push(message); }")
        assertEquals("undefined", web.script("typeof sluide.figuresChanged"))

        web.morph(body("One", "graph LR\n  A --> B\n"))
        web.script("sluide.renderDiagrams().then(function () { window.ended = true; })")
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { web.script("window.ended") == true }

        assertEquals("", web.script("window.errors.join()"))
    }

    @Test
    fun `figures that cannot be told keep no later diagram from being drawn`(robot: FxRobot) {
        val web = show(robot, body("One"))
        web.script("sluide.figuresChanged = function () { throw new Error('broken'); }")

        web.morph(body("One", "graph LR\n  A --> B\n"))
        web.awaitDrawn(1)
        web.morph(body("One", "graph LR\n  A --> B\n", "graph LR\n  C --> D\n"))

        web.awaitDrawn(2)
    }

    @Test
    fun `the linked nodes of a new diagram are marked`(robot: FxRobot) {
        val web = show(robot, body("One"))

        web.morph(body("One", "graph LR\n  A --> B\n", links = "B"))

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            web.script("document.querySelector('pre.mermaid [data-node-link]')?.getAttribute('data-node-link')") == "B"
        }
    }

    @Test
    fun `load draws the diagram of the text it is given`(robot: FxRobot) {
        val web = fx { WebView() }
        robot.interact { container.children.setAll(web) }

        robot.interact {
            MermaidPreview.load(
                web.engine,
                Path.of("a.mmd"),
                "graph LR\n  A --> Loaded\n",
                false,
                Path.of("."),
            )
        }

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { web.drawnText().contains("Loaded") }
    }
}
