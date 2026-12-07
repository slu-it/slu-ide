package dev.sluide.ide.explorer

import dev.sluide.editors.core.FileView
import javafx.geometry.Pos
import javafx.scene.layout.Pane
import javafx.scene.layout.StackPane
import javafx.scene.shape.Rectangle
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which screen points a view's node contains for the drag routing (ADR 0206): its bounds, cut by the clip of an
 * ancestor. Needs a scene for the screen coordinates. Needs a display, see `uiTest`.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class ViewSurfaceUiTest {
    private class PlainView(
        override val node: Pane,
    ) : FileView {
        override fun reload() {}
    }

    private val wide =
        Pane().apply {
            setMinSize(300.0, 50.0)
            setMaxSize(300.0, 50.0)
        }
    private val narrow =
        Pane().apply {
            setMinSize(100.0, 50.0)
            setMaxSize(100.0, 50.0)
        }

    /** A side that cuts what it holds at 150 px, with [wide] in it; and one without a clip with [narrow] in it. */
    private val clipped = StackPane(wide).apply { alignment = Pos.TOP_LEFT }
    private val open = StackPane(narrow).apply { alignment = Pos.TOP_LEFT }

    @Start
    fun start(stage: Stage) {
        clipped.setPrefSize(150.0, 100.0)
        clipped.setMaxSize(150.0, 100.0)
        clipped.clip = Rectangle(150.0, 100.0)
        open.setPrefSize(200.0, 100.0)
        stage.scene = javafx.scene.Scene(javafx.scene.layout.VBox(clipped, open), 400.0, 300.0)
        stage.show()
    }

    private fun contains(
        view: Pane,
        x: Double,
        y: Double,
    ): Boolean =
        WaitForAsyncUtils
            .asyncFx<Boolean> {
                val screen = view.localToScreen(x, y)
                ViewSurface(PlainView(view)).contains(screen.x, screen.y)
            }.get()

    @Test
    fun `a point in the node is contained, one beside it or beyond an ancestor's clip is not`() {
        assertTrue(contains(wide, 10.0, 10.0), "in the node")
        assertFalse(contains(wide, 200.0, 10.0), "in the node but beyond the clip of its side")
        assertFalse(contains(wide, 10.0, 60.0), "below the node")
        assertTrue(contains(narrow, 90.0, 10.0), "in a node in a side without a clip")
        assertFalse(contains(narrow, 150.0, 10.0), "in the side, beside the narrower node")
    }

    @Test
    fun `a node that is not in a scene contains nothing`() {
        val lone = Pane().apply { setPrefSize(100.0, 100.0) }
        assertFalse(ViewSurface(PlainView(lone)).contains(0.0, 0.0))
    }
}
