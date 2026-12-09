package dev.sluide.editors.githubactions

import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.PreviewMode
import dev.sluide.editors.preview.sourceArea
import dev.sluide.githubactions.WorkflowParser
import dev.sluide.textediting.CommentSyntax
import javafx.scene.Scene
import javafx.scene.control.Label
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
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The workflow graph follows the unsaved text (ADR 0209) in a real WebView with the bundled parser and Mermaid: a LOAD
 * preview that keeps its graph until the next one is there and reports a parser that fails. Needs a display, see the
 * `uiTest` Gradle task.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class WorkflowLiveUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    /** The parse of a text waits for this latch, which a test replaces to hold one. */
    private val gate = AtomicReference(CountDownLatch(0))

    /** The texts the parser was asked for, in order. */
    private val parsing = CopyOnWriteArrayList<String>()

    private val parser =
        WorkflowParser { fileName, text ->
            parsing.add(text)
            gate.get().await(20, TimeUnit.SECONDS)
            if ("boom" in text) error("boom")
            WebViewWorkflowParser.shared.parse(fileName, text)
        }

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 1000.0, 500.0)
        stage.show()
    }

    @AfterEach
    fun openGate() = gate.get().countDown()

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun workflow(job: String) =
        "on: push\njobs:\n  $job:\n    runs-on: ubuntu-latest\n    steps:\n      - run: echo\n"

    private fun PreviewFileView.page(): String =
        fx { webView.engine.executeScript("document.body.textContent") as String }

    private fun PreviewFileView.notice(): String? =
        fx {
            val banner = node.lookup(".preview-problem")
            if (banner?.isVisible == true) (banner.lookup(".label") as Label).text else null
        }

    private fun await(condition: () -> Boolean) = WaitForAsyncUtils.waitFor(30, TimeUnit.SECONDS) { condition() }

    private fun open(robot: FxRobot): PreviewFileView {
        val file = dir.resolve("ci.yml").apply { writeText(workflow("first")) }
        val view =
            fx {
                PreviewFileView(
                    file,
                    WorkflowFileViewer().sourceHighlighter,
                    WorkflowPreview(parser),
                    CommentSyntax.HASH,
                    liveFloor = Duration.ofMillis(50),
                )
            }
        robot.interact {
            container.children.setAll(view.node)
            view.mode.set(PreviewMode.SPLIT)
            view.liveEnabled.set(true)
        }
        await { "first" in view.page() }
        return view
    }

    private fun PreviewFileView.edit(
        robot: FxRobot,
        text: String,
    ) = robot.interact { sourceArea.replaceText(0, sourceArea.length, text) }

    @Test
    fun `an edit keeps the graph on the page, with no reading note, until the new graph is there`(robot: FxRobot) {
        val view = open(robot)
        val held = CountDownLatch(1)
        gate.set(held)

        view.edit(robot, workflow("second"))
        // The view asked for the new text: the parser is called while the page is chosen, then held.
        await { workflow("second") in parsing }
        // A note loaded now would show within moments; nothing signals a load that does not happen.
        Thread.sleep(500)
        assertTrue("first" in view.page(), view.page())
        assertFalse(WorkflowPreview.READING in view.page(), "no note between the two graphs")

        held.countDown()

        await { "second" in view.page() }
        assertFalse(WorkflowPreview.READING in view.page())
    }

    @Test
    fun `a parser that fails keeps the graph and says why, a good text hides the notice`(robot: FxRobot) {
        val view = open(robot)

        view.edit(robot, workflow("boom"))

        await { view.notice() != null }
        assertEquals("Showing the last valid text — The workflow parser failed: boom", view.notice())
        assertTrue("first" in view.page(), view.page())

        view.edit(robot, workflow("third"))

        await { view.notice() == null }
        await { "third" in view.page() }
    }
}
