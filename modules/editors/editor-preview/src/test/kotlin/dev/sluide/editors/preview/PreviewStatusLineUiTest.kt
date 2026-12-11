package dev.sluide.editors.preview

import dev.sluide.editors.core.FileViewHost
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.control.ToggleButton
import javafx.scene.layout.BorderPane
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The status line of the source editor in a preview view (ADR 0213). Needs a display, see the `uiTest` Gradle task. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewStatusLineUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    private fun show(robot: FxRobot): PreviewFileView {
        val file = dir.resolve("a.prv").apply { writeText("# Title\n") }
        // A WebView must be created on the FX thread, as the editor area does.
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    SplitPreviewViewer().open(
                        file,
                    ) as PreviewFileView
                }.get()
        robot.interact { container.children.setAll(view.node) }
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { view.webView.engine.loadWorker.state == Worker.State.SUCCEEDED }.get()
        }
        WaitForAsyncUtils.waitForFxEvents()
        return view
    }

    private fun <T> fx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun FxRobot.modeButton(mode: PreviewMode) =
        lookup(".preview-mode").queryAllAs(ToggleButton::class.java).single { it.text == mode.label }

    @Test
    fun `the status line sits below the whole view in every mode`(robot: FxRobot) {
        val view = show(robot)
        // The line shows its items once the view has a host.
        robot.interact {
            view.host =
                object : FileViewHost {
                    override fun openFile(file: Path) = false

                    override fun openWebPage(uri: URI) {}
                }
        }
        val root = view.node as BorderPane
        val line = view.source.statusLine

        // That the editor leaves the line to the view (`ownStatusLine = false`) is a contract, not seen in the scene.
        assertSame(line, fx { root.bottom }, "below the view in Split")
        for (mode in PreviewMode.entries) {
            robot.interact { robot.modeButton(mode).fire() }
            assertSame(line, fx { root.bottom }, "below the view in $mode")
            assertTrue(fx { line.scene != null && line.isVisible }, "in the scene and visible in $mode")
        }
    }

    @Test
    fun `the status line shows the caret position except in Preview`(robot: FxRobot) {
        val view = show(robot)
        assertTrue(fx { view.source.statusLineCaretShown.get() }, "shown in Split")

        robot.interact { robot.modeButton(PreviewMode.PREVIEW).fire() }
        assertFalse(fx { view.source.statusLineCaretShown.get() }, "hidden in Preview")

        robot.interact { robot.modeButton(PreviewMode.SPLIT).fire() }
        assertTrue(fx { view.source.statusLineCaretShown.get() }, "shown again in Split")

        robot.interact { robot.modeButton(PreviewMode.SOURCE).fire() }
        assertTrue(fx { view.source.statusLineCaretShown.get() }, "shown in Source")
    }
}
