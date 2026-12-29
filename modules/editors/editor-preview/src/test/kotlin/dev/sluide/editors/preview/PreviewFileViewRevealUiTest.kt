package dev.sluide.editors.preview

import dev.sluide.editors.core.TextRange
import javafx.scene.Scene
import javafx.scene.control.TextField
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** [PreviewFileView.revealRange]: the source shows the range, and the focus stays. */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class PreviewFileViewRevealUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 800.0, 400.0)
        stage.show()
    }

    @ParameterizedTest(name = "from {0} to {1}")
    @CsvSource("PREVIEW, SPLIT", "SOURCE, SOURCE")
    fun `revealRange selects in the source, shown beside a lone preview, without taking the focus`(
        from: PreviewMode,
        expected: PreviewMode,
        robot: FxRobot,
    ) {
        val file = dir.resolve("a.prv").apply { writeText("# Title\nsecond line\n") }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    SplitPreviewViewer().open(
                        file,
                    ) as PreviewFileView
                }.get()
        val elsewhere = TextField()
        robot.interact {
            container.children.setAll(view.node, elsewhere)
            view.mode.set(from)
            elsewhere.requestFocus()
        }

        robot.interact { view.revealRange(TextRange(1, 0, 1, 6)) }

        robot.interact {
            assertEquals(expected, view.mode.get())
            assertEquals("second", (view.node.lookup(".code-area") as CodeArea).selectedText)
            assertSame(elsewhere, container.scene.focusOwner)
            view.dispose()
        }
    }
}
