package dev.sluide.editors.asciidoc

import dev.sluide.editors.asciidoc.engine.startedEngine
import dev.sluide.editors.core.syntaxHighlighters
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.sourceArea
import dev.sluide.filewatcher.FileWatcher
import javafx.application.Platform
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * The viewer's wiring as Spring builds it (the bean's constructor, the app's [FileWatcher], the FX thread): an `.adoc`
 * file opened by [AsciidocFileViewer] shows Asciidoctor's page beside its source, the page follows the source's
 * scrolling and renders again when an included file changes. Needs a display: the page is WebKit's, and the file
 * watcher reports on the FX thread.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class AsciidocFileViewerUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    private val watcher = FileWatcher(Platform::runLater, 50.milliseconds)

    private val viewer =
        AsciidocFileViewer(
            syntaxHighlighters("dev.sluide.editors.asciidoc.highlight"),
            FenceRenderers(emptyList()),
            shared,
            watcher,
        )

    private var view: PreviewFileView? = null

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 900.0, 500.0)
        stage.show()
    }

    @AfterEach
    fun close() {
        fx { view?.dispose() }
        watcher.close()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get(10, TimeUnit.SECONDS)

    private fun PreviewFileView.script(code: String): Any? = fx { webView.engine.executeScript(code) }

    private fun open(
        robot: FxRobot,
        text: String,
    ): PreviewFileView {
        val file = dir.resolve("guide.adoc").apply { writeText(text) }
        val shown = fx { viewer.open(file) as PreviewFileView }
        view = shown
        robot.interact { container.children.setAll(shown.node) }
        return shown
    }

    private fun PreviewFileView.awaitText(
        query: String,
        text: String,
    ) = WaitForAsyncUtils.waitFor(15, TimeUnit.SECONDS) {
        script("(document.querySelector('$query') || {}).textContent") == text
    }

    @Test
    fun `an opened AsciiDoc file shows its page, which scrolls with the source`(robot: FxRobot) {
        val shown = open(robot, "= Guide\n\n" + (1..200).joinToString("\n\n") { "Paragraph $it." } + "\n")
        shown.awaitText("h1", "Guide")
        shown.awaitText(".paragraph p", "Paragraph 1.")
        WaitForAsyncUtils.waitForFxEvents()

        // Line 100 is "Paragraph 50.".
        robot.interact { shown.sourceArea.showParagraphAtTop(100) }

        val top =
            "[].slice.call(document.querySelectorAll('.paragraph'))" +
                ".filter(function (p) { return p.textContent.trim() == 'Paragraph 50.'; })[0].getBoundingClientRect().top"
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { abs((shown.script(top) as Number).toDouble()) <= 5.0 }
        assertTrue((shown.script("window.scrollY") as Number).toDouble() > 100.0)
    }

    @Test
    fun `the page renders again when an included file is saved`(robot: FxRobot) {
        dir.resolve("part.adoc").writeText("Old part.\n")
        val shown = open(robot, "= Guide\n\ninclude::part.adoc[]\n")
        shown.awaitText(".paragraph p", "Old part.")

        dir.resolve("part.adoc").writeText("New part.\n")

        // The macOS JDK polls for changes every 2 s.
        shown.awaitText(".paragraph p", "New part.")
    }

    private companion object {
        /** The real engine, started once for the class. */
        val shared by lazy { startedEngine() }
    }
}
