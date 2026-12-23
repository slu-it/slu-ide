package dev.sluide.ide.editors

import dev.sluide.editors.asciidoc.AsciidocFileViewer
import dev.sluide.editors.core.SyntaxHighlighters
import dev.sluide.editors.markdown.MarkdownFileViewer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.fireMouseAt
import dev.sluide.filewatcher.FileWatcher
import javafx.application.ColorScheme
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.scene.paint.Color
import javafx.scene.web.WebView
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.awt.image.BufferedImage
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.function.Supplier
import javax.imageio.ImageIO
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Maximizing the images and diagrams of the previews that offer it (ADR 0219), with the app's viewers and fence
 * renderers: the wiring of each format with its real page. The view itself is tested in editor-preview. Needs a display:
 * two pages of WebKit, real mouse events.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewFiguresUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    private var view: PreviewFileView? = null

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 900.0, 500.0)
        stage.sizeToScene()
        stage.show()
        // After it is shown: the ThemedWindows of an earlier main window test of this JVM make every window dark then.
        stage.scene.preferences.colorScheme = ColorScheme.LIGHT
    }

    @AfterEach
    fun close() {
        fx {
            view?.dispose()
            container.scene.preferences.colorScheme = ColorScheme.LIGHT
        }
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get(10, TimeUnit.SECONDS)

    /** Also within a mutation run's time limit; the first drawing starts PlantUML, which is slow. */
    private fun until(
        what: String,
        condition: () -> Boolean,
    ) {
        runCatching { WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS) { condition() } }
        assertTrue(condition(), what)
        WaitForAsyncUtils.waitForFxEvents()
    }

    private fun WebView.script(code: String): Any? = fx { engine.executeScript(code) }

    private val shown get() = checkNotNull(view)

    /** The web view of the maximized figure, the second one of the view, `null` while none is open. */
    private val maximized: WebView?
        get() =
            fx {
                shown.node
                    .lookupAll(
                        ".web-view",
                    ).filterIsInstance<WebView>()
                    .firstOrNull { it !== shown.webView }
            }

    private val counter: String?
        get() =
            fx {
                shown.node
                    .lookupAll(".label")
                    .filterIsInstance<Label>()
                    .map { it.text }
                    .firstOrNull { it.matches(Regex("\\d+ / \\d+")) }
            }

    private val message get() = fx { (shown.node.lookup(".figure-view-message") as Label).text }

    private fun closeFigure() =
        fx {
            shown.node
                .lookupAll(".button")
                .filterIsInstance<Button>()
                .single { it.tooltip?.text == "Close (Escape)" }
                .fire()
        }

    private fun show(
        robot: FxRobot,
        opened: PreviewFileView,
    ) {
        view = opened
        robot.interact { container.children.setAll(opened.node) }
    }

    /** Frames enough for the page's scroll events and the mouse move WebKit sends after them. */
    private fun settle() {
        shown.webView.script(
            "window.frames_ = 0; (function f() { if (++window.frames_ < 5) requestAnimationFrame(f) })()",
        )
        until("frames") { shown.webView.script("window.frames_") == 5 }
    }

    /** The middle of what the expression [element] gives in the document's page. */
    private fun middleOf(element: String): Pair<Double, Double> {
        val sides =
            shown.webView.script(
                "(function (r) { return (r.left + r.width / 2) + ',' + (r.top + r.height / 2) })" +
                    "($element.getBoundingClientRect())",
            ) as String
        val (x, y) = sides.split(',').map { it.toDouble() }
        return x to y
    }

    /** Hovers the figure [selector] and clicks its Maximize icon, as a pointer does; then waits for the figure. */
    private fun maximize(selector: String): WebView {
        val web = shown.webView
        web.script("document.querySelector('$selector').scrollIntoView({ block: 'center' })")
        settle()
        val (x, y) = middleOf("document.querySelector('$selector')")
        fx {
            web.fireMouseAt(MouseEvent.MOUSE_MOVED, 1.0, 1.0)
            web.fireMouseAt(MouseEvent.MOUSE_MOVED, x, y)
        }
        until("the icon on $selector") {
            web.script("!!document.querySelector('.figure-maximize.shown')") == true
        }
        assertEquals(24, web.script("document.querySelector('.figure-maximize').offsetWidth"), "the icon's width")
        assertEquals(24, web.script("document.querySelector('.figure-maximize').offsetHeight"), "the icon's height")
        val (iconX, iconY) = middleOf("document.querySelector('.figure-maximize')")
        fx {
            web.fireMouseAt(MouseEvent.MOUSE_MOVED, iconX, iconY)
            for (type in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                web.fireMouseAt(type, iconX, iconY, MouseButton.PRIMARY, clickCount = 1)
            }
        }
        until("a maximized view of $selector") {
            maximized?.script("!!window.sluide && !!document.querySelector('$FIGURE')") == true
        }
        return checkNotNull(maximized)
    }

    private fun WebView.paintedInTheMiddle(): Color =
        fx { snapshot(null, null).let { it.pixelReader.getColor(it.width.toInt() / 2, it.height.toInt() / 2) } }

    private fun WebView.awaitDrawn(text: String) =
        until("a drawing with $text") {
            (script("(document.querySelector('$FIGURE') || {}).textContent") as? String)?.contains(text) == true
        }

    private fun openMarkdown(
        robot: FxRobot,
        markdown: String,
    ) {
        val file = dir.resolve("notes.md").apply { writeText(markdown) }
        // As MarkdownMermaidUiTest: a slow runner's live update must not turn live updates off.
        show(
            robot,
            fx {
                val viewer = MarkdownFileViewer(AllHighlighters.registry, TestFences.registry)
                PreviewFileView(
                    file,
                    viewer.sourceHighlighter,
                    viewer.newPreview(),
                    viewer.comment,
                    liveLimit = Duration.ofMinutes(1),
                )
            },
        )
    }

    private fun redPng() {
        val image = BufferedImage(200, 150, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            color = java.awt.Color.RED
            fillRect(0, 0, 200, 150)
            dispose()
        }
        ImageIO.write(image, "png", dir.resolve("red.png").toFile())
    }

    private fun awaitFigures(selectors: List<String>) =
        until("the drawn figures") {
            selectors.all {
                shown.webView.script(
                    "(function (e) { return !!e && e.getBoundingClientRect().height > 40 &&" +
                        " e.complete !== false })(document.querySelector('$it'))",
                ) == true
            }
        }

    @Test
    fun `a Markdown file's image and diagrams are maximized through their icons`(robot: FxRobot) {
        redPng()
        openMarkdown(
            robot,
            "# Figures\n\n![red](red.png)\n\n```mermaid\n$FLOW\n```\n\n```plantuml\nAlice -> Bob : hello\n```\n",
        )
        awaitFigures(listOf(PNG, MERMAID, PLANTUML))

        val png = maximize(PNG)
        until("the red image") { png.paintedInTheMiddle() == Color.RED }
        assertEquals(200, png.script("document.querySelector('$FIGURE').naturalWidth"))
        assertEquals("1 / 3", counter)
        closeFigure()

        val mermaid = maximize(MERMAID)
        mermaid.awaitDrawn("Stop")
        assertEquals("2 / 3", counter)
        closeFigure()

        val plantUml = maximize(PLANTUML)
        val source = "atob(document.querySelector('$FIGURE').getAttribute('src').split(',')[1])"
        until("the PlantUML drawing") { plantUml.script("$source.indexOf('Alice') >= 0") == true }
        assertTrue(
            (plantUml.script("document.querySelector('$FIGURE').getBoundingClientRect().width") as Number).toInt() > 40,
        )
        assertEquals("3 / 3", counter)
    }

    @Test
    fun `a maximized Mermaid diagram follows the source and the theme`(robot: FxRobot) {
        openMarkdown(robot, "# Flow\n\n```mermaid\n$FLOW\n```\n")
        awaitFigures(listOf(MERMAID))
        val page = maximize(MERMAID)
        page.awaitDrawn("Stop")
        fx { shown.liveEnabled.set(true) }

        fx { shown.source.replaceText("# Flow\n\n```mermaid\ngraph LR\n  Start --> End\n```\n") }
        page.awaitDrawn("End")
        assertEquals("", message)

        fx { shown.source.replaceText("# Flow\n\n```mermaid\nflowchart LR\n  A -->\n```\n") }
        until("the message") { message == "Does not parse, showing the last drawing" }
        page.awaitDrawn("End")

        fx { shown.source.replaceText("# Flow\n\n```mermaid\ngraph LR\n  Start --> End\n```\n") }
        until("the message gone") { message == "" }
        val fill = "getComputedStyle(document.querySelector('$FIGURE .node rect')).fill"
        val light = page.script(fill)
        fx { container.scene.preferences.colorScheme = ColorScheme.DARK }
        val inDocument = "getComputedStyle(document.querySelector('$MERMAID .node rect')).fill"
        until("the dark colours") {
            val drawn = shown.webView.script("(document.querySelector('$MERMAID .node rect') || null) && $inDocument")
            drawn != null && drawn != light && page.script(fill) == drawn
        }
        assertEquals(true, page.script("document.body.classList.contains('dark')"))
    }

    @Test
    fun `an AsciiDoc file's image and diagram are maximized, light in the dark theme`(robot: FxRobot) {
        redPng()
        fx { container.scene.preferences.colorScheme = ColorScheme.DARK }
        val file =
            dir.resolve("notes.adoc").apply {
                writeText("= Figures\n\nimage::red.png[red]\n\n[plantuml]\n----\nAlice -> Bob : hello\n----\n")
            }
        // As Spring builds the viewer, with the real engine, which starts when the view opens.
        AnnotationConfigApplicationContext().use { context ->
            context.registerBean(SyntaxHighlighters::class.java, Supplier { AllHighlighters.registry })
            context.registerBean(FenceRenderers::class.java, Supplier { TestFences.registry })
            context.register(FileWatcher::class.java, AsciidocFileViewer::class.java)
            context.scan("dev.sluide.editors.asciidoc.engine")
            context.refresh()
            val viewer = context.getBean(AsciidocFileViewer::class.java)
            show(robot, fx { viewer.open(file) as PreviewFileView })
            awaitFigures(listOf(PNG, PLANTUML))

            val png = maximize(PNG)
            until("the red image") { png.paintedInTheMiddle() == Color.RED }
            assertEquals("1 / 2", counter)
            assertLight(png)
            closeFigure()

            val plantUml = maximize(PLANTUML)
            val source = "atob(document.querySelector('$FIGURE').getAttribute('src').split(',')[1])"
            until("the PlantUML drawing") { plantUml.script("$source.indexOf('Alice') >= 0") == true }
            assertEquals("2 / 2", counter)
            assertLight(plantUml)

            fx { shown.dispose() }
            view = null
        }
    }

    private fun assertLight(page: WebView) {
        assertEquals(false, page.script("document.body.classList.contains('dark')"))
        val corner = fx { page.snapshot(null, null).pixelReader.getColor(2, 2) }
        assertTrue(corner.brightness > 0.9, "$corner")
    }

    private companion object {
        /** The shown figure in the maximized page. */
        const val FIGURE = "body > img, body > div > svg"

        const val PNG = "img[alt=red]"
        const val MERMAID = "pre.mermaid > svg"
        const val PLANTUML = "img.plantuml-light"

        const val FLOW = "graph LR\n  Start --> Stop"
    }
}
