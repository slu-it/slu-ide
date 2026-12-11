package dev.sluide.editors.markupediting

import dev.sluide.editors.core.CodeEditorExtensions
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.KotlinSampleViewer
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.core.WordCountResult
import dev.sluide.editors.core.WordCounter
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
 * The word count status item on a real code view ([WordCountExtension], ADR 0206, ADR 0211): where it applies, the
 * connections from the editor's text and selection to the counter and the label, the dropping of a result for an older
 * text, and the end of the updates with the handle. What counts as a word is `WordRulesTest`'s and each format's. Needs a display: the status bar and the editor's change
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

    private class Shown(
        val area: CodeArea,
        val editor: ExtensibleCodeEditor,
        val handle: AutoCloseable?,
    )

    private val us = NumberFormat.getIntegerInstance(Locale.US)

    /** Counts the words split at spaces, the selected part as a text of its own; notes the thread it was asked on. */
    private class SpaceCounter : WordCounter {
        val threads = LinkedBlockingQueue<String>()

        override fun count(
            text: String,
            selection: IndexRange,
        ): WordCountResult {
            threads.add(Thread.currentThread().name)

            fun words(part: String) = part.split(' ').count { it.isNotEmpty() }
            val selected =
                if (selection.length == 0) null else words(text.substring(selection.start, selection.end))
            return WordCountResult(words(text), selected)
        }
    }

    private fun show(
        robot: FxRobot,
        text: String,
        executor: Executor? = null,
        debounce: Duration = 20.milliseconds,
        name: String = "notes.doc",
        counter: WordCounter = SpaceCounter(),
    ): Shown {
        val file = dir.resolve(name).apply { writeText(text) }
        val appliesTo = { path: Path -> path.fileName.toString().endsWith(".doc") }
        // Without an executor the extension makes its own, on a thread of the given name.
        val extension =
            if (executor == null) {
                WordCountExtension(appliesTo, counter, "test-word-count", debounce, format = { us })
            } else {
                WordCountExtension(appliesTo, counter, "test-word-count", debounce, executor, { us })
            }
        var handle: AutoCloseable? = null
        val extensions =
            CodeEditorExtensions().apply {
                add { editor: ExtensibleCodeEditor ->
                    handle = extension.extend(editor)
                    handle
                }
            }
        var editor: ExtensibleCodeEditor? = null
        extensions.add {
            editor = it
            null
        }
        val view = onFx<FileView> { KotlinSampleViewer().open(file) }
        robot.interact {
            container.children.setAll(view.node)
            view.host = fileViewHost(extensions)
        }
        return Shown(robot.lookup(".code-area").queryAs(CodeArea::class.java), checkNotNull(editor), handle)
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
    fun `a code view shows the words its counter counts in a status item, counted on a thread of the given name`(
        robot: FxRobot,
    ) {
        val counter = SpaceCounter()
        show(robot, "one two three", counter = counter)

        robot.awaitLabel("3 words · < 1 min")
        assertTrue(checkNotNull(counter.threads.poll(5, TimeUnit.SECONDS)).startsWith("test-word-count"))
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
    fun `a file the extension does not apply to gets no status item`(robot: FxRobot) {
        val shown = show(robot, "one two", name = "notes.txt")

        assertNull(shown.handle)
        assertNull(onFx { label(robot) })
    }
}
