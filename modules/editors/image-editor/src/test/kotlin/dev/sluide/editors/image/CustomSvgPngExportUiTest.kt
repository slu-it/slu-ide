package dev.sluide.editors.image

import dev.sluide.editors.preview.ExportControls
import dev.sluide.editors.preview.SvgMeasurer
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/** The custom-size PNG export of an SVG through an [ExportControls]. Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class CustomSvgPngExportUiTest {
    @TempDir
    lateinit var dir: Path

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(StackPane(), 200.0, 100.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun logo(): Path = dir.resolve("logo.svg").apply { writeText(LOGO) }

    /** Runs [custom] through an [ExportControls]; returns the reports and whether the button is enabled again. */
    private fun chosen(
        custom: CustomSvgPngExport,
        file: Path,
    ): Pair<List<String>, ExportControls> {
        val reports = CopyOnWriteArrayList<String>()
        val controls =
            fx {
                ExportControls(listOf(custom), { file }, { "" }, { null }, { null }).apply {
                    report = { reports += it }
                    confirmOverwrite = { true }
                }
            }
        fx { controls.export(custom) }
        // The button is disabled from the call on, so that this does not return before the choice is made.
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS) { !fx { controls.button.isDisable } }
        WaitForAsyncUtils.waitForFxEvents()
        return reports.toList() to controls
    }

    @Test
    fun `a custom size is asked for after measuring and written as name-WxH`() {
        val file = logo()
        val asked = CopyOnWriteArrayList<Pair<Int, Int>>()
        val custom = CustomSvgPngExport()
        custom.ask = { _, natural ->
            asked += natural
            32 to 16
        }
        assertEquals(emptyList(), chosen(custom, file).first)
        assertEquals(listOf(40 to 20), asked)
        val image = assertNotNull(ImageIO.read(dir.resolve("logo-32x16.png").toFile()))
        assertEquals(32 to 16, image.width to image.height)

        // Cancel: nothing is written or reported.
        val before = dir.listDirectoryEntries().toSet()
        custom.ask = { _, _ -> null }
        assertEquals(emptyList(), chosen(custom, file).first)
        assertEquals(before, dir.listDirectoryEntries().toSet())
    }

    @Test
    fun `a failing measurement is reported and the button is enabled again`() {
        val custom = CustomSvgPngExport(measurer = SvgMeasurer { throw IOException("Not an SVG image") })
        custom.ask = { _, _ -> error("not asked") }
        val (reports, controls) = chosen(custom, logo())
        assertEquals(listOf("Could not export logo.svg: Not an SVG image"), reports)
        assertFalse(fx { controls.button.isDisable })
    }

    private companion object {
        /** 40 x 20, the left half red, the right half transparent. */
        const val LOGO =
            "<svg xmlns='http://www.w3.org/2000/svg' width='40' height='20'><rect width='20' height='20' fill='red'/></svg>"
    }
}
