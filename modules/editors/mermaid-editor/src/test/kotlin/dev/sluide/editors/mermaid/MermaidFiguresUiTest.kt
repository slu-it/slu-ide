package dev.sluide.editors.mermaid

import dev.sluide.editors.preview.FenceBlock
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.FigureAssets
import dev.sluide.editors.preview.PreviewPage
import dev.sluide.editors.preview.loadPage
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import javafx.stage.Stage
import org.jsoup.Jsoup
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Mermaid fences as figures of a page that can maximize them ([FigureAssets], ADR 0219): the marks [MermaidFences] sets
 * fit what the bundled Mermaid leaves in the page. Needs a display (`uiTest`).
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MermaidFiguresUiTest {
    private lateinit var web: WebView

    @Start
    fun start(stage: Stage) {
        web = WebView()
        stage.scene = Scene(StackPane(web), 800.0, 600.0)
        stage.show()
    }

    private fun script(code: String): Any? = WaitForAsyncUtils.asyncFx<Any?> { web.engine.executeScript(code) }.get()

    @Test
    fun `a fence is pending until its drawing is finished, then drawn, or failed with Mermaid's error drawing`() {
        val fences = FenceRenderers(listOf(MermaidFenceRenderer())).sessions({}, Runnable::run)
        val html =
            listOf("graph LR\n  A --> B\n", "graph LR\n  A -->\n", "sequenceDiagram\n  A->>B: hi\n").joinToString("") {
                val block = FenceBlock("mermaid", it, 0, 1, "Line")
                checkNotNull(fences.sessionFor(block)).placeholder(block)
            }
        val body = Jsoup.parseBodyFragment(html).body()
        fences.insert(body)
        // Every change in a diagram's block, with its state and whether Mermaid is at work in it (its own <div>).
        body.appendElement("script").text(
            "window.seen = []; new MutationObserver(function () {" +
                " if (!window.sluide || !sluide.figures) return;" +
                " JSON.parse(sluide.figures.list()).forEach(function (figure, i) {" +
                " var busy = document.querySelectorAll('pre.mermaid')[i].querySelector('pre > div') ? ' busy' : '';" +
                " var entry = i + ' ' + figure.state + busy;" +
                " if (window.seen.indexOf(entry) < 0) window.seen.push(entry); }); })" +
                ".observe(document.body, { childList: true, subtree: true });",
        )

        WaitForAsyncUtils
            .asyncFx { web.engine.loadPage(PreviewPage.render(body, false, FigureAssets.all + fences.assets())) }
            .get()

        val states = "window.sluide && sluide.figures && JSON.parse(sluide.figures.list()).map(f => f.state).join()"
        WaitForAsyncUtils.waitFor(20, TimeUnit.SECONDS) { script("$states === 'drawn,failed,drawn'") == true }
        val seen = (script("window.seen.join()") as String).split(',')
        assertTrue("0 pending" in seen, "$seen")
        assertEquals(emptyList(), seen.filter { it.endsWith("drawn busy") }, "a drawing in the making is not drawn")
        assertTrue("0 pending busy" in seen, "$seen")
    }
}
