package dev.sluide.editors.markupediting

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.KotlinSampleViewer
import dev.sluide.editors.core.WordCountResult
import dev.sluide.editors.core.WordCounter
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
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test

/**
 * The connection from [WordCountExtension] to the words item of a real code view's status line (ADR 0213): the
 * extension's counter is the one that counts, and closing its handle takes it away. The counting is `editor-core`'s,
 * what counts as a word each format's. Needs a display: the status line exists only in a view in a scene.
 */
@Tag("ui")
@ExtendWith(ApplicationExtension::class)
class WordCountStatusUiTest {
    @TempDir
    lateinit var dir: Path

    private val container = StackPane()

    @Start
    fun start(stage: Stage) {
        stage.scene = Scene(container, 900.0, 400.0)
        stage.show()
    }

    /** Counts the spaces plus 100 as words, so that the shared rules would count differently. */
    private val counter = WordCounter { text, _ -> WordCountResult(text.count { it == ' ' } + 100, null) }

    private fun show(
        robot: FxRobot,
        name: String,
    ): AutoCloseable? {
        val file = dir.resolve(name).apply { writeText("one two") }
        val extension = WordCountExtension({ it.fileName.toString().endsWith(".doc") }, counter)
        var handle: AutoCloseable? = null
        val extensions =
            CodeEditorExtensions().apply {
                add { editor: ExtensibleCodeEditor ->
                    handle = extension.extend(editor)
                    handle
                }
            }
        val view = onFx<FileView> { KotlinSampleViewer().open(file) }
        robot.interact {
            container.children.setAll(view.node)
            view.host = fileViewHost(extensions)
        }
        return handle
    }

    private fun <T> onFx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    private fun words(robot: FxRobot): String? =
        onFx {
            robot
                .lookup(".status-words")
                .queryAllAs(Label::class.java)
                .firstOrNull()
                ?.text
        }

    private fun FxRobot.awaitWords(expected: String?) {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) { words(this) == expected }
    }

    @Test
    fun `the words item shows the extension count, and closing the handle removes it`(robot: FxRobot) {
        val handle = show(robot, "notes.doc")

        robot.awaitWords("101 words")

        // A Kotlin view has no default counter, so closing leaves no words item.
        robot.interact { checkNotNull(handle).close() }
        robot.awaitWords(null)
    }
}
