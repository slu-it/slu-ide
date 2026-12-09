package dev.sluide.editors.markdown

import dev.sluide.editors.preview.loadPage
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.web.WebView
import javafx.stage.Stage
import netscape.javascript.JSObject
import org.jsoup.Jsoup
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
