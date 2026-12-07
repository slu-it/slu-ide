package dev.sluide.editors.markdown.checks

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.core.WindowServices
import dev.sluide.editors.markdown.MarkdownFileViewer
import dev.sluide.editors.markdown.TestFences
import dev.sluide.editors.markdown.TestHighlighters
import dev.sluide.editors.preview.PreviewFileView
import dev.sluide.editors.preview.sourceArea
import javafx.scene.Scene
import javafx.scene.control.IndexRange
import javafx.scene.control.Label
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.fxmisc.richtext.CodeArea
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.testfx.api.FxRobot
import org.testfx.framework.junit5.ApplicationExtension
import org.testfx.framework.junit5.Start
import org.testfx.util.WaitForAsyncUtils
import java.net.URI
import java.nio.file.Path
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * The word count status item on a real Markdown view ([WordCountExtension], ADR 0206): the connections from the
 * editor's text and selection to the label, the dropping of a result for an older text, and the end of the updates
 * with the handle. What counts as a word is [WordCountTest]'s. Needs a display: the status bar and the editor's change
 * and selection events exist only in a view in a scene.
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

    /** An executor that runs what it is given only when told to, to hold a result back. */
    private class HeldExecutor : Executor {
        val tasks = LinkedBlockingQueue<Runnable>()

        override fun execute(command: Runnable) {
            tasks.add(command)
        }

        fun runNext() = tasks.poll(5, TimeUnit.SECONDS)?.run() ?: error("nothing was submitted")
    }

    /** A window that has [extensions] for its code editors. */
    private class WordCountHost(
        extensions: CodeEditorExtensions,
    ) : FileViewHost {
        private val services = WindowServices().apply { register(CodeEditorExtensions::class.java, extensions) }

        override fun openFile(file: Path) = false

        override fun openWebPage(uri: URI) {}

        override fun <T : Any> windowService(type: Class<T>): T? = services.get(type)
    }

    private class Shown(
        val area: CodeArea,
        val editor: ExtensibleCodeEditor,
        val handle: AutoCloseable?,
    )

    private val us = NumberFormat.getIntegerInstance(Locale.US)

    private fun show(
        robot: FxRobot,
        markdown: String,
        executor: Executor = Executor { Thread(it).apply { isDaemon = true }.start() },
        debounce: Duration = 20.milliseconds,
        name: String = "README.md",
    ): Shown {
        val file = dir.resolve(name).apply { writeText(markdown) }
        val view =
            WaitForAsyncUtils
                .asyncFx<PreviewFileView> {
                    MarkdownFileViewer(TestHighlighters.registry, TestFences.registry).open(file) as PreviewFileView
                }.get()
        val extension = WordCountExtension(debounce, executor) { us }
        var handle: AutoCloseable? = null
        var shownEditor: ExtensibleCodeEditor? = null
        val extensions =
            CodeEditorExtensions().apply {
                add { editor: ExtensibleCodeEditor ->
                    shownEditor = editor
                    handle = extension.extend(editor)
                    handle
                }
            }
        robot.interact {
            container.children.setAll(view.node)
            view.host = WordCountHost(extensions)
        }
        WaitForAsyncUtils.waitForFxEvents()
        return Shown(view.sourceArea, checkNotNull(shownEditor), handle)
    }

    private fun <T> onFx(block: () -> T): T = WaitForAsyncUtils.asyncFx<T> { block() }.get()

    /** The status item's label; call it on the FX thread, like everything that reads a node's properties. */
    private fun label(robot: FxRobot): Label? =
        robot.lookup("#word-count-status").queryAllAs(Label::class.java).firstOrNull()

    private fun textOf(robot: FxRobot): String? = onFx { label(robot)?.text }

    private fun FxRobot.awaitLabel(expected: String) {
        WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS) {
            WaitForAsyncUtils.asyncFx<Boolean> { label(this)?.text == expected }.get()
        }
    }

    @Test
    fun `a Markdown view shows the words of its text in a status item`(robot: FxRobot) {
        show(robot, "one two three")

        robot.awaitLabel("3 words · < 1 min")
        assertTrue(onFx { assertNotNull(label(robot)).stylesheets.single().endsWith("word-count.css") })
        assertTrue(
            onFx { "word-count-status" in assertNotNull(label(robot)).styleClass },
            "the class the stylesheet styles",
        )
    }

    @Test
    fun `a selection shows how many of all words it holds, none shows the count again`(robot: FxRobot) {
        val shown = show(robot, "one two three")
        robot.awaitLabel("3 words · < 1 min")

        robot.interact { shown.area.selectRange(0, 7) }
        robot.awaitLabel("2 of 3 words")

        robot.interact { shown.area.moveTo(2) }
        robot.awaitLabel("3 words · < 1 min")
    }

    @Test
    fun `typing updates the count`(robot: FxRobot) {
        val shown = show(robot, "one two three")
        robot.awaitLabel("3 words · < 1 min")

        // Applied by the editor's edit API with the selection kept, so that only the change of the text says it (a
        // typed edit moves the caret, which the selection subscription reports as well).
        robot.interact { shown.editor.applyEdits(listOf(OffsetEdit(13, 13, " four five")), IndexRange(0, 0)) }

        robot.awaitLabel("5 words · < 1 min")
    }

    @Test
    fun `a result for a text that has changed since is dropped`(robot: FxRobot) {
        val held = HeldExecutor()
        val shown = show(robot, "one two three", held)
        robot.interact { shown.area.insertText(13, " four") }

        held.runNext()
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals("", textOf(robot), "the count of the old text is not shown")

        // Later changes (the caret moving after the edit) may queue more jobs; the last one shows the final count.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (textOf(robot) != "4 words · < 1 min") {
            check(System.nanoTime() < deadline) { "the count of the last text never showed" }
            held.tasks.poll(50, TimeUnit.MILLISECONDS)?.run()
            WaitForAsyncUtils.waitForFxEvents()
        }
    }

    @Test
    fun `closing the handle removes the item and ends the updates, also of a result on its way`(robot: FxRobot) {
        val held = HeldExecutor()
        val shown = show(robot, "one two three", held, debounce = 200.milliseconds)
        val kept = checkNotNull(onFx { label(robot) })

        // No edit before the close: the queued result is for the current text and only the close stops it.
        robot.interact { checkNotNull(shown.handle).close() }
        held.runNext()
        WaitForAsyncUtils.waitForFxEvents()
        assertEquals("", onFx { kept.text }, "a result that arrives after the close is not shown")
        robot.interact { shown.area.insertText(0, "x ") }
        robot.interact { shown.area.selectRange(0, 3) }
        // A negative check without a signal: nothing is submitted for the changes, though the debounce has long passed.
        WaitForAsyncUtils.sleep(600, TimeUnit.MILLISECONDS)

        assertNull(onFx { label(robot) }, "the item is gone")
        assertTrue(held.tasks.isEmpty(), "no job was submitted after the close")
    }

    @Test
    fun `a file that is no Markdown gets no status item`(robot: FxRobot) {
        val shown = show(robot, "one two", name = "notes.txt")

        assertNull(shown.handle)
        assertNull(onFx { label(robot) })
    }
}
