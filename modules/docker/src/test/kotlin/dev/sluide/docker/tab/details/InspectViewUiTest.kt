package dev.sluide.docker.tab.details

import javafx.scene.Parent
import javafx.scene.Scene
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Inspect tab's JSON needs a scene: its code display styles the keys as JSON. Needs a display. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class InspectViewUiTest {
    private lateinit var view: InspectView

    @Start
    fun start(stage: Stage) {
        view = InspectView()
        stage.scene = Scene(view.node as Parent, 400.0, 300.0)
        stage.show()
    }

    @Test
    fun `the inspect JSON is highlighted as JSON`(robot: FxRobot) {
        robot.interact { view.show("{\"a\": 1}") }

        assertEquals("{\"a\": 1}", view.text)
        // The highlighting runs in the background; the key `"a"` starts at offset 1.
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils
                .asyncFx<Boolean> { "property" in (view.node.lookup(".code-area") as CodeArea).getStyleOfChar(1) }
                .get()
        }
    }
}
