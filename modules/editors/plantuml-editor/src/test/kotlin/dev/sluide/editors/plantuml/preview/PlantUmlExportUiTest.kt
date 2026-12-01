package dev.sluide.editors.plantuml.preview

import dev.sluide.editors.plantuml.TestHighlighters
import dev.sluide.editors.plantuml.engine.PlantUml
import dev.sluide.editors.preview.PreviewFileView
import javafx.application.Platform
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The Export menu of the PlantUML preview, with the real engine. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PlantUmlExportUiTest {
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
        name: String,
        text: String,
        viewer: PlantUmlFileViewer = PlantUmlFileViewer(TestHighlighters.registry),
    ): PreviewFileView {
        val file = dir.resolve(name).apply { writeText(text) }
        val view = WaitForAsyncUtils.asyncFx<PreviewFileView> { viewer.open(file) as PreviewFileView }.get()
        robot.interact { container.children.setAll(view.node) }
        return view
    }

    private fun exported(
        view: PreviewFileView,
        label: String,
    ): List<String> {
        val reports = mutableListOf<String>()
        val export = checkNotNull(view.export)
        export.report = { reports += it }
        val item = export.button.items.single { it.text == label }
        WaitForAsyncUtils.asyncFx<Unit> { item.fire() }.get()
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { !export.button.isDisable }.get()
        }
        WaitForAsyncUtils.waitForFxEvents()
        return reports
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    @Test
    fun `the Export menu of a PlantUML file lists the SVG and PNG items and SVG writes the diagram beside it`(
        robot: FxRobot,
    ) {
        val view = open(robot, "diagram.puml", "@startuml\nAlice -> Bob : hi\n@enduml\n")
        assertEquals(
            listOf("SVG", "PNG 100%", "PNG 200%", "PNG 300%", "PNG Custom…"),
            fx { checkNotNull(view.export).button.items.map { it.text } },
        )
        assertTrue(exported(view, "SVG").isEmpty())
        assertTrue(dir.resolve("diagram.svg").readText().startsWith("<svg"))
    }

    @Test
    fun `PNG Custom of a PlantUML file asks on the FX thread and writes every diagram at its scaled size`(
        robot: FxRobot,
    ) {
        val askedOnFx = CopyOnWriteArrayList<Boolean>()
        val naturals = CopyOnWriteArrayList<Pair<Int, Int>>()
        val viewer =
            PlantUmlFileViewer(
                TestHighlighters.registry,
                ask = { _, natural ->
                    askedOnFx += Platform.isFxApplicationThread()
                    naturals += natural
                    natural.first * 2 to natural.second * 2
                },
            ) { source, line -> PlantUml.shared.render(source, line) }
        val source =
            "@startuml\nAlice -> Bob : hi\n@enduml\n@startuml\nA -> B : a much longer label than that\n@enduml\n"
        val view = open(robot, "diagram.puml", source, viewer)
        assertEquals(emptyList(), exported(view, "PNG Custom…"))
        assertEquals(listOf(true), askedOnFx)
        val (width, height) = naturals.single().let { it.first * 2 to it.second * 2 }
        val first = assertNotNull(ImageIO.read(dir.resolve("diagram-${width}x$height.png").toFile()))
        assertEquals(width to height, first.width to first.height)
        val second = dir.listDirectoryEntries("diagram-2-*.png").single()
        val (secondWidth, secondHeight) =
            Regex("diagram-2-(\\d+)x(\\d+)\\.png").matchEntire(second.fileName.toString())!!.destructured
        val image = assertNotNull(ImageIO.read(second.toFile()))
        assertEquals(secondWidth.toInt() to secondHeight.toInt(), image.width to image.height)
        // Both diagrams are drawn at twice their natural size: the longer label makes the second the wider.
        assertTrue(image.width > first.width, "${image.width} x ${first.width}")
    }

    @Test
    fun `a PlantUML file without a drawable diagram reports why and writes nothing`(robot: FxRobot) {
        val view = open(robot, "diagram.puml", "@startuml\nthis is no diagram\n@enduml\n")
        val reports = exported(view, "SVG")
        assertEquals(1, reports.size, reports.toString())
        assertTrue(reports.single().startsWith("Could not export diagram.puml: Line "), reports.toString())
        assertFalse(dir.resolve("diagram.svg").exists())
    }
}
