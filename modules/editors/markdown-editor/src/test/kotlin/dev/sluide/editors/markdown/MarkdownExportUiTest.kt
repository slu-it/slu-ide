package dev.sluide.editors.markdown

import dev.sluide.editors.core.WrappingToolbar
import dev.sluide.editors.preview.FakeFenceRenderer
import dev.sluide.editors.preview.FenceRenderers
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.MenuButton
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
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Export menu of the Markdown preview. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class MarkdownExportUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun open(
        robot: FxRobot,
        text: String,
        fences: FenceRenderers = TestFences.registry,
    ): PreviewFileView {
        val file = dir.resolve("notes.md").apply { writeText(text) }
        val viewer = MarkdownFileViewer(TestHighlighters.registry, fences)
        val view = WaitForAsyncUtils.asyncFx<PreviewFileView> { viewer.open(file) as PreviewFileView }.get()
        robot.interact { container.children.setAll(view.node) }
        return view
    }

    private fun exported(view: PreviewFileView): List<String> {
        val reports = mutableListOf<String>()
        val export = checkNotNull(view.export)
        export.report = { reports += it }
        val item = export.button.items.single { it.text == "HTML" }
        WaitForAsyncUtils.asyncFx<Unit> { item.fire() }.get()
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { !export.button.isDisable }.get()
        }
        WaitForAsyncUtils.waitForFxEvents()
        return reports
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun toolbarChildren(robot: FxRobot) =
        fx {
            robot
                .lookup(".preview-toolbar")
                .query<WrappingToolbar>()
                .let { it.leading + it.trailing }
        }

    @Test
    fun `Export is right of the TOC button and goes in Source`(robot: FxRobot) {
        val view = open(robot, "# Hi")
        val children = toolbarChildren(robot)
        val export = robot.lookup(".preview-export").query<MenuButton>()
        assertTrue(children.indexOf(robot.lookup(".toc-button").query<Node>()) < children.indexOf(export))
        robot.interact { view.mode.value = PreviewMode.SOURCE }
        assertTrue(fx { !export.isVisible && !export.isManaged }, "hidden in Source")
        robot.interact { view.mode.value = PreviewMode.PREVIEW }
        assertTrue(fx { export.isVisible && export.isManaged })
    }

    @Test
    fun `the Export button is as high as its neighbours, with a gap to the control after it`(robot: FxRobot) {
        open(robot, "# Hi")
        WaitForAsyncUtils.waitForFxEvents()
        val export = robot.lookup(".preview-export").query<MenuButton>()
        val sameHeight = robot.lookup(".toc-button").query<Node>()
        val after = robot.lookup(".zoom-controls").query<Node>()
        fx {
            assertEquals(sameHeight.boundsInParent.height, export.boundsInParent.height, 0.5)
            assertTrue(after.boundsInParent.minX - export.boundsInParent.maxX >= 6.0, "a gap after Export")
        }
    }

    @Test
    fun `exporting writes the page beside the file`(robot: FxRobot) {
        val view = open(robot, "# Hello export\n")
        assertTrue(exported(view).isEmpty())
        assertTrue(dir.resolve("notes.html").readText().contains("Hello export"))
    }

    @Test
    fun `an existing page is only replaced if the user agrees`(robot: FxRobot) {
        val view = open(robot, "# New\n")
        val target = dir.resolve("notes.html").apply { writeText("old") }
        val asked = mutableListOf<Path>()
        val export = checkNotNull(view.export)

        export.confirmOverwrite = {
            asked.addAll(it)
            false
        }
        exported(view)
        assertEquals(listOf(target), asked)
        assertEquals("old", target.readText())

        export.confirmOverwrite = {
            asked.addAll(it)
            true
        }
        exported(view)
        assertEquals(2, asked.size)
        assertTrue(target.readText().contains("New"))
    }

    @Test
    fun `images that cannot be embedded and fences that cannot be drawn are reported`(robot: FxRobot) {
        val view =
            open(robot, "![x](missing.png)\n\n```fake\nA\n```\n", FakeFenceRenderer().registry())
        val report = exported(view).single()
        assertTrue(report.startsWith("Exported notes.html, with problems:\n"), report)
        assertTrue("Image not embedded: missing.png" in report, report)
        assertTrue("fake problem" in report, report)
        // Each problem starts its own line, once.
        assertEquals(1, Regex("Image not embedded").findAll(report).count(), report)
        assertEquals(1, Regex("fake problem").findAll(report).count(), report)
        assertEquals(
            listOf("Exported notes.html, with problems:", "Image not embedded: missing.png", "fake problem"),
            report.lines().take(3),
        )
        assertTrue(dir.resolve("notes.html").exists())
        assertEquals(
            listOf("drawn A"),
            Jsoup.parse(dir.resolve("notes.html").readText()).select("p.drawn").map { it.text() },
        )
    }
}
