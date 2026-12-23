package dev.sluide.ide.editors

import dev.sluide.editors.markdown.MarkdownFileViewer
import dev.sluide.editors.preview.PreviewFileView
import javafx.application.ColorScheme
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.jsoup.Jsoup
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.time.Duration
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Markdown files with Mermaid fences, in a real WebView and with the app's fence renderers: drawn in the preview, and
 * reported by the HTML export. What only markdown-editor and mermaid-editor together show. Needs a display, see the `uiTest`
 * Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MarkdownMermaidUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun show(
        robot: FxRobot,
        markdown: String,
    ): PreviewFileView {
        val file = dir.resolve("notes.md").apply { writeText(markdown) }
        // A WebView must be created on the FX thread, as the editor area does. A live update measured over the limit
        // turns live updates off (ADR 0209), as a slow CI runner's once did: the limit is not what these tests check.
        val view =
            fx {
                val viewer = MarkdownFileViewer(AllHighlighters.registry, TestFences.registry)
                PreviewFileView(
                    file,
                    viewer.sourceHighlighter,
                    viewer.newPreview(),
                    viewer.comment,
                    liveLimit = Duration.ofMinutes(1),
                )
            }
        robot.interact { container.children.setAll(view.node) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }
        }
        WaitForAsyncUtils.waitForFxEvents()
        return view
    }

    private fun PreviewFileView.script(code: String): Any? = fx { webView.engine.executeScript(code) }

    @Test
    fun `mermaid diagrams are drawn, again in the other colour scheme`(robot: FxRobot) {
        val view = show(robot, "# Flow\n\n```mermaid\ngraph LR\n  Start --> Stop\n```\n")
        val drawn = "document.querySelectorAll('pre.mermaid svg').length"

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { (view.script(drawn) as Number).toInt() == 1 }
        assertTrue((view.script("document.querySelector('pre.mermaid svg').textContent") as String).contains("Start"))

        robot.interact { container.scene.preferences.colorScheme = ColorScheme.DARK }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { (view.script(drawn) as Number).toInt() == 1 }
        assertTrue((view.script("document.querySelector('pre.mermaid svg').textContent") as String).contains("Stop"))
    }

    @Test
    fun `with live updates a diagram stays drawn while the text around it changes and is drawn again when it changes`(
        robot: FxRobot,
    ) {
        val view = show(robot, "# Flow\n\n```mermaid\ngraph LR\n  Start --> Stop\n```\n")
        val drawn = "document.querySelectorAll('pre.mermaid svg').length"
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { (view.script(drawn) as Number).toInt() == 1 }
        view.script("window.drawing = document.querySelector('pre.mermaid svg')")
        robot.interact { view.liveEnabled.set(true) }

        robot.interact { view.source.replaceText("# Flow chart\n\n\n```mermaid\ngraph LR\n  Start --> Stop\n```\n") }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.pageIsCurrent() } }

        assertEquals(true, view.script("window.drawing === document.querySelector('pre.mermaid svg')"))
        assertEquals("3", view.script("document.querySelector('pre.mermaid').getAttribute('data-line')"))

        robot.interact { view.source.replaceText("# Flow chart\n\n\n```mermaid\ngraph LR\n  Start --> End\n```\n") }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            view
                .script("var svg = document.querySelector('pre.mermaid svg'); svg ? svg.textContent : ''")
                .toString()
                .contains("End")
        }
        assertEquals(false, view.script("window.drawing === document.querySelector('pre.mermaid svg')"))
    }

    /** Exports [view]'s `notes.md` to HTML; what it told the user, nothing without problems. */
    private fun export(view: PreviewFileView): List<String> {
        val reports = mutableListOf<String>()
        val export = checkNotNull(view.export)
        export.report = { reports += it }
        val item = export.button.items.single { it.text == "HTML" }
        fx { item.fire() }
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS) { fx { !export.button.isDisable } }
        WaitForAsyncUtils.waitForFxEvents()
        return reports
    }

    @Test
    fun `an export draws the Mermaid and the PlantUML fences of one page`(robot: FxRobot) {
        val view = show(robot, "```mermaid\ngraph LR\n  Start --> Stop\n```\n\n```plantuml\nAlice -> Bob\n```\n")

        val reports = export(view)

        val body = Jsoup.parse(dir.resolve("notes.html").readText()).body()
        val mermaid = body.select("div.diagram > div.diagram-light > svg")
        assertEquals(listOf(true), mermaid.map { "Start" in it.text() && "Stop" in it.text() }, "$reports")
        val plantUml = body.select("img.plantuml-light").map { it.attr("src").substringAfter("base64,") }
        assertEquals(listOf(true), plantUml.map { "Alice" in String(Base64.getDecoder().decode(it)) }, "$reports")
        assertEquals(emptyList(), reports)
    }

    @Test
    fun `an export reports images that cannot be embedded and diagrams that cannot be drawn, each problem once`(
        robot: FxRobot,
    ) {
        val view = show(robot, "![x](missing.png)\n\n```mermaid\nflowchart LR\n  A -->\n```\n")

        val report = export(view).single()

        assertTrue(report.startsWith("Exported notes.html, with problems:\n"), report)
        assertTrue("Image not embedded: missing.png" in report, report)
        assertTrue("Diagram 1 could not be drawn: " in report, report)
        // Mermaid's message has several lines; each problem starts its own, once.
        assertEquals(1, Regex("Image not embedded").findAll(report).count(), report)
        assertEquals(1, Regex("could not be drawn").findAll(report).count(), report)
        assertEquals(
            listOf("Exported notes.html, with problems:", "Image not embedded: missing.png"),
            report.lines().take(2),
        )
        assertTrue(dir.resolve("notes.html").exists())
        assertNotNull(Jsoup.parse(dir.resolve("notes.html").readText()).selectFirst("pre.mermaid.error"))
    }
}
