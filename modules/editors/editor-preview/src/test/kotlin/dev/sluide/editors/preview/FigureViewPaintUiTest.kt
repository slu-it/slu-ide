package dev.sluide.editors.preview

import javafx.scene.Scene
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.assertEquals

/**
 * What the maximized view paints while its figure moves (ADR 0219). Needs a display: WebKit moves what is painted
 * already, and only its pixels show what it leaves behind.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
internal class FigureViewPaintUiTest {
    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 600.0, 420.0)
        // The stage is another test's too, which may have changed its size.
        stage.sizeToScene()
        stage.show()
    }

    @ParameterizedTest
    @CsvSource("35, 40", "-35, 40", "35, -40", "-35, -40")
    fun `a diagonal drag leaves nothing old in the view`(
        stepX: Int,
        stepY: Int,
    ) {
        val opened = OpenFigureView(container, cells())
        val page = opened.page
        page.fx { opened.view.zoom.actualSize() }
        page.script("window.scrollTo(900, 500)")
        page.settle()

        page.fx { page.web.fireMouseAt(MouseEvent.MOUSE_PRESSED, 300.0, 200.0, MouseButton.PRIMARY, 1) }
        for (step in 1..3) {
            val x = 300.0 + step * stepX
            val y = 200.0 + step * stepY
            page.fx { page.web.fireMouseAt(MouseEvent.MOUSE_DRAGGED, x, y, MouseButton.PRIMARY, 1) }
            // Painted step by step, as for a hand.
            page.settle()
        }

        val left = 900 - 3 * stepX
        val top = 500 - 3 * stepY
        assertEquals("$left,$top", page.script("scrollX + ',' + scrollY"))
        assertEquals(emptyList(), wrongPixels(page, left, top), "places that show another part of the figure")
    }

    /** Every fifth pixel of the page scrolled to ([left], [top]) that has not the colour of the figure there. */
    private fun wrongPixels(
        page: FiguresPage,
        left: Int,
        top: Int,
    ): List<Pair<Int, Int>> {
        val shot = page.fx { page.web.snapshot(null, null) }
        val columns = 0 until shot.width.toInt() - SCROLLBAR step 5
        val rows = 0 until shot.height.toInt() - SCROLLBAR step 5
        return rows.flatMap { y -> columns.map { it to y } }.filter { (x, y) ->
            shot.pixelReader.getArgb(x, y) != colour(x + left - MARGIN, y + top - MARGIN)
        }
    }

    private fun colour(
        x: Int,
        y: Int,
    ): Int {
        val column = x / CELL
        val row = y / CELL
        return (0xff shl 24) or (column * 37 % 256 shl 16) or (row * 53 % 256 shl 8) or ((column * 11 + row * 29) % 256)
    }

    /** An image of 2400 x 1500 in cells of 20 x 20, none coloured as one near it. */
    private fun cells(): FigureContent {
        val image = BufferedImage(2400, 1500, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until image.height) for (x in 0 until image.width) image.setRGB(x, y, colour(x, y))
        val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        val data = Base64.getEncoder().encodeToString(png)
        return FigureContent("<img alt=\"\" src=\"data:image/png;base64,$data\">", FigureKind.BITMAP, false)
    }

    private companion object {
        const val CELL = 20

        /** The page's padding around the figure. */
        const val MARGIN = 16

        /** More than the width of a scrollbar, which is painted over the figure. */
        const val SCROLLBAR = 20
    }
}
