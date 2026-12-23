package dev.sluide.ide.editors

import dev.sluide.editors.markdown.MarkdownFileViewer
import dev.sluide.editors.notebook.NotebookFileViewer
import dev.sluide.editors.plantuml.FakeDrawing
import dev.sluide.editors.plantuml.fakePlantUmlFenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import javafx.application.ColorScheme
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Markdown files and notebooks with PlantUML fences, in a real WebView: what only the app's modules together show. The
 * fences are drawn by the real engine of plantuml-editor, or by its fake in the test fixtures. Needs a display, see the
 * `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PlantUmlFencesUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    /** How often the views asked the engine to draw. */
    private val renders = AtomicInteger()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun PreviewFileView.script(code: String): Any? = fx { webView.engine.executeScript(code) }

    private fun PreviewFileView.number(code: String) = (script(code) as Number).toDouble()

    /** Waits until the view's first page is loaded: "Drawing the diagram…" loads at once, without the engine. */
    private fun PreviewFileView.awaitLoaded() =
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            fx { webView.engine.loadWorker.state == Worker.State.SUCCEEDED }
        }

    /**
     * Waits until the page is loaded and [condition] holds in it; the first drawing starts PlantUML, which is slow. Also
     * within a mutation run's time limit, so that a drawing never shown fails.
     */
    private fun PreviewFileView.awaitTrue(condition: String) =
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS) {
            fx { webView.engine.loadWorker.state == Worker.State.SUCCEEDED } && script(condition) == true
        }

    /** Waits until the page shows [count] drawn diagrams of the theme's variant, loaded. */
    private fun PreviewFileView.awaitDiagrams(count: Int) =
        awaitTrue(
            "(function () { var all = document.querySelectorAll('.plantuml-diagram img');" +
                " var shown = Array.prototype.filter.call(all," +
                " function (img) { return getComputedStyle(img).display !== 'none'; });" +
                " return shown.length === $count" +
                " && shown.every(function (img) { return img.complete && img.naturalWidth > 0; }); })()",
        )

    /** The number of pixels inside the shown variant of the diagram [index] that [ink] counts, in a snapshot. */
    private fun PreviewFileView.inkIn(
        index: Int,
        variant: String = if (script("document.body.classList.contains('dark')") == true) "dark" else "light",
        ink: (Double) -> Boolean,
    ): Int {
        fun side(name: String) =
            number("document.querySelectorAll('img.plantuml-$variant')[$index].getBoundingClientRect().$name").toInt()
        val (left, top, right, bottom) = listOf(side("left"), side("top"), side("right"), side("bottom"))
        val image = fx { webView.snapshot(null, null) }
        var count = 0
        for (x in left + 1 until minOf(right, image.width.toInt()) step 2) {
            for (y in top + 1 until minOf(bottom, image.height.toInt()) step 2) {
                if (ink(image.pixelReader.getColor(x, y).brightness)) count++
            }
        }
        return count
    }

    /** Opens [markdown] as `notes.md` with [with], shows it and waits for its first page. */
    private fun showMarkdown(
        robot: FxRobot,
        markdown: String,
        with: MarkdownFileViewer,
    ): PreviewFileView {
        val view = fx { with.open(dir.resolve("notes.md").apply { writeText(markdown) }) as PreviewFileView }
        robot.interact { container.children.setAll(view.node) }
        view.awaitLoaded()
        return view
    }

    @Test
    fun `a Markdown file paints its PlantUML fence apart from the next block, the dark variant without a reload`(
        robot: FxRobot,
    ) {
        // The viewer as Spring creates it: the app's engine, results handed to the FX thread by Platform.runLater.
        val view =
            showMarkdown(
                robot,
                "# Notes\n\n```plantuml\nAlice -> Bob : hello\n```\nAfter the diagram\n",
                MarkdownFileViewer(AllHighlighters.registry, TestFences.registry),
            )

        view.awaitDiagrams(1)
        // Loaded and decoded is not yet painted.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.inkIn(0) { it < 0.4 } > 20 }
        val gap =
            "document.querySelector('div.plantuml + p').getBoundingClientRect().top" +
                " - document.querySelector('div.plantuml').getBoundingClientRect().bottom"
        assertEquals(16.0, view.number(gap), 0.5, "the gap between the diagram and the paragraph after it")

        view.script("window.loadedBefore = true")
        robot.interact { container.scene.preferences.colorScheme = ColorScheme.DARK }
        view.awaitTrue("document.body.classList.contains('dark')")

        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.inkIn(0) { it > 0.6 } > 20 }
        assertEquals("none", view.script("getComputedStyle(document.querySelector('img.plantuml-light')).display"))
        assertEquals(true, view.script("window.loadedBefore === true"), "the page was not loaded again")
    }

    @Test
    fun `a long Markdown file shown alone keeps its place when a drawing arrives and while an edited fence is redrawn`(
        robot: FxRobot,
    ) {
        val held = CompletableFuture<FakeDrawing>()
        // The edited text's drawing never comes.
        val markdown =
            MarkdownFileViewer(
                AllHighlighters.registry,
                FenceRenderers(
                    listOf(
                        fakePlantUmlFenceRenderer { _, _ ->
                            if (renders.incrementAndGet() == 1) held else CompletableFuture()
                        },
                    ),
                ),
            )
        val paragraphs = (1..60).joinToString("") { "Paragraph $it\n\n" }
        val file = "$paragraphs```plantuml\nAlice -> Bob : hello\n```\n\n$paragraphs"
        val view = showMarkdown(robot, file, markdown)
        robot.interact { view.mode.set(PreviewMode.PREVIEW) }
        val middle = view.number("document.documentElement.scrollHeight") / 2
        view.script("window.scrollTo(0, $middle)")
        val scrolled = view.number("window.scrollY")
        assertTrue(scrolled > 1000, "scrolled to the middle: $scrolled")
        view.script("window.loadedBefore = true")

        held.complete(FakeDrawing(listOf(FakeDrawing.Drawn(SVG, SVG))))
        view.awaitDiagrams(1)

        assertEquals(true, view.script("window.loadedBefore === true"), "updated in place (ADR 0209)")
        assertEquals(scrolled, view.number("window.scrollY"), 1.0)

        // The block after the fence's, on line 120.
        val below = "document.querySelector('[data-line=\"120\"]').nextElementSibling.getBoundingClientRect().top"
        val top = view.number(below)
        val edited = file.replace("hello", "bye")
        dir.resolve("notes.md").writeText(edited)
        robot.interact { view.reload() }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { fx { view.shownText == edited } }

        assertEquals(2, renders.get(), "the edited text is drawn")
        assertEquals(scrolled, view.number("window.scrollY"), 1.0)
        assertEquals(top, view.number(below), 1.0, "the content below the fence stays where it was")
    }

    @Test
    fun `a notebook's Markdown cell paints its PlantUML fence, without a Maximize icon`(robot: FxRobot) {
        val json = """{"cells": [{"cell_type": "markdown", "source": "```plantuml\nAlice -> Bob : hello\n```\n"}]}"""
        val file = dir.resolve("diagram.ipynb").apply { writeText(json) }
        // The viewer as Spring creates it: the app's engine, results handed to the FX thread by Platform.runLater.
        val view =
            fx { NotebookFileViewer(AllHighlighters.registry, TestFences.rendering()).open(file) as PreviewFileView }
        robot.interact { container.children.setAll(view.node) }

        // The first drawing starts PlantUML, which is slow.
        view.awaitDiagrams(1)
        // Loaded and decoded is not yet painted.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { view.inkIn(0) { it < 0.4 } > 20 }
        // Only Markdown and AsciiDoc files load the figures' script (ADR 0219), which adds the icon to the page.
        assertEquals(0, view.script("document.querySelectorAll('.figure-maximize').length"))
    }

    private companion object {
        /** A drawn diagram: a red box, 100 x 40. */
        const val SVG =
            "<svg xmlns='http://www.w3.org/2000/svg' width='100' height='40'><rect width='100' height='40' fill='red'/></svg>"
    }
}
