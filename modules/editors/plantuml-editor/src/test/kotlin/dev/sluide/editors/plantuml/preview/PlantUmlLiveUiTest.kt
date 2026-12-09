package dev.sluide.editors.plantuml.preview

import dev.sluide.editors.plantuml.TestHighlighters
import dev.sluide.editors.plantuml.engine.PlantUml
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.sourceArea
import dev.sluide.textediting.CommentSyntax
import javafx.scene.Scene
import javafx.scene.control.Label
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
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The PlantUML preview follows the unsaved text (ADR 0209) with the real engine in a real WebView: a LOAD preview, whose
 * drawing arrives later and whose notice for a text that does not draw comes from the preview itself. Needs a display,
 * see `uiTest`.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PlantUmlLiveUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun diagram(label: String) = "@startuml\nAlice -> Bob : $label\n@enduml\n"

    /** The first diagram's light image source on the page, null while there is none. */
    private fun PreviewFileView.shown(): String? =
        fx {
            webView.engine.executeScript(
                "document.querySelector('img.plantuml-light') ? document.querySelector('img.plantuml-light').src : null",
            ) as String?
        }

    private fun PreviewFileView.notice(): String? =
        fx {
            val banner = node.lookup(".preview-problem")
            if (banner?.isVisible == true) (banner.lookup(".label") as Label).text else null
        }

    private fun <T> await(
        what: String,
        value: () -> T?,
    ): T {
        var found: T? = null
        WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS) { value().also { found = it } != null }
        return found ?: error(what)
    }

    private fun open(robot: FxRobot): Pair<PreviewFileView, String> {
        val file = dir.resolve("a.puml").apply { writeText(diagram("one")) }
        val preview = PlantUmlPreview({ source, firstLine -> PlantUml.shared.render(source, firstLine) })
        val view =
            fx {
                PreviewFileView(
                    file,
                    checkNotNull(TestHighlighters.registry.forLanguage("plantuml")),
                    preview,
                    CommentSyntax.PLANTUML,
                    liveFloor = Duration.ofMillis(50),
                )
            }
        robot.interact {
            container.children.setAll(view.node)
            view.liveEnabled.set(true)
        }
        return view to await("the first diagram") { view.shown()?.takeIf { it.startsWith("data:") } }
    }

    @Test
    fun `an edit draws the unsaved text`(robot: FxRobot) {
        val (view, one) = open(robot)

        robot.interact { view.sourceArea.replaceText(0, view.sourceArea.length, diagram("two")) }

        await("the new diagram") { view.shown()?.takeIf { it.startsWith("data:") && it != one } }
        assertEquals(null, view.notice())
    }

    @Test
    fun `a syntax error keeps the last diagram and says why, fixing it hides the notice`(robot: FxRobot) {
        val (view, one) = open(robot)

        robot.interact {
            view.sourceArea.replaceText(
                0,
                view.sourceArea.length,
                "@startuml\nAlice -> Bob\nthis is no diagram\n@enduml\n",
            )
        }

        val notice = await("the notice") { view.notice() }
        assertTrue(notice.startsWith("Showing the last valid text — Line 3: "), notice)
        assertEquals(one, view.shown())

        robot.interact { view.sourceArea.replaceText(0, view.sourceArea.length, diagram("three")) }

        await("the notice gone") { if (view.notice() == null) true else null }
        await("the new diagram") { view.shown()?.takeIf { it.startsWith("data:") && it != one } }
    }
}
