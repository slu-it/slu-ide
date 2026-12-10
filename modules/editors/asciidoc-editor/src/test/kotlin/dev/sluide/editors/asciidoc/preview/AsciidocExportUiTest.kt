package dev.sluide.editors.asciidoc.preview

import dev.sluide.editors.asciidoc.engine.startedEngine
import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.PreviewFileView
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
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * The Export button of the AsciiDoc preview's toolbar: it lives in the view's toolbar, which needs a scene. Needs a
 * display, see the `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class AsciidocExportUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    private val watcher = FileWatcher(Platform::runLater, 50.milliseconds)

    private var view: PreviewFileView? = null

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 900.0, 500.0)
        stage.show()
    }

    @AfterEach
    fun close() {
        view?.let { opened -> WaitForAsyncUtils.asyncFx<Unit> { opened.dispose() }.get() }
        watcher.close()
    }

    @Test
    fun `Export offers HTML and writes the page beside the file`(robot: FxRobot) {
        val file = dir.resolve("doc.adoc").apply { writeText("= Exported\n\nHello export.\n") }
        val preview = AsciidocPreview(engine, FenceRenderers(emptyList()), { null }, watcher::watch)
        val opened =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    PreviewFileView(
                        file,
                        CoreHighlighters.json,
                        preview,
                    )
                }.get()
        view = opened
        robot.interact { container.children.setAll(opened.node) }
        val reports = mutableListOf<String>()
        val export = checkNotNull(opened.export)
        export.report = { reports += it }

        assertEquals(listOf("HTML"), export.button.items.map { it.text })
        val item = export.button.items.single()
        WaitForAsyncUtils.asyncFx<Unit> { item.fire() }.get()
        WaitForAsyncUtils.waitFor(60, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { !export.button.isDisable }.get() &&
                dir.resolve("doc.html").toFile().exists()
        }
        WaitForAsyncUtils.waitForFxEvents()

        assertTrue("Hello export." in dir.resolve("doc.html").readText())
        assertEquals(emptyList(), reports)
    }

    private companion object {
        val engine by lazy { startedEngine() }
    }
}
