package dev.sluide.editors.markupediting

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.scene.control.IndexRange
import javafx.scene.control.Label
import javafx.util.Duration.millis
import java.nio.file.Path
import java.text.NumberFormat
import java.util.concurrent.Executor
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

private val STYLESHEET =
    checkNotNull(WordCountStatus::class.java.getResource("/dev/sluide/editors/markupediting/word-count.css"))
        .toExternalForm()

/** The words of a text and of a part of it, as [WordCounter] counts them; [selected] is null without a selection. */
data class WordCountResult(
    val words: Int,
    val selected: Int?,
)

/** Counts the words of [text] and, when [selection] is not empty, of the selected part; off the FX thread. */
fun interface WordCounter {
    fun count(
        text: String,
        selection: IndexRange,
    ): WordCountResult
}

/**
 * The word count of the sources [appliesTo] accepts, as a status item below the text (ADR 0206, ADR 0151, ADR 0211):
 * each editor gets a [WordCountStatus] that is counted by [counter] [debounce] after the text or the selection last
 * changed, on [executor] (one thread; the default is a named one, [threadName], ADR 0060), labelled with [format]'s
 * digit grouping ([wordCountLabel]).
 */
class WordCountExtension(
    private val appliesTo: (Path) -> Boolean,
    private val counter: WordCounter,
    threadName: String,
    private val debounce: Duration = 300.milliseconds,
    private val executor: Executor = NamedThreads.single(threadName),
    private val format: () -> NumberFormat = { NumberFormat.getIntegerInstance() },
) : CodeEditorExtension {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? =
        if (appliesTo(editor.file.value)) WordCountStatus(editor, counter, debounce, executor, format) else null
}

/**
 * The status item of one editor: a label with the words of the editor's text, or "N of M words" while text is
 * selected. The text and selection are read on the FX thread when the [debounce] after the last change is over; the
 * words are counted by [counter] on [executor], and the label is set back on the FX thread, unless the text or
 * selection changed meanwhile (the change counts again) or the status was closed. Counted at once at the start.
 * Closing removes the item, the pending count and the listeners. FX thread, except the counting.
 */
private class WordCountStatus(
    private val editor: ExtensibleCodeEditor,
    private val counter: WordCounter,
    debounce: Duration,
    private val executor: Executor,
    private val format: () -> NumberFormat,
) : AutoCloseable {
    private val label =
        Label().apply {
            id = "word-count-status"
            styleClass += "word-count-status"
            // On the item itself: the editor's stylesheets apply to the text area only, not to the status bar.
            stylesheets += STYLESHEET
        }
    private val item = editor.addStatusItem(label)
    private val pause = PauseTransition(millis(debounce.inWholeMilliseconds.toDouble()))
    private var closed = false

    /** One more with every change of the text or selection; a result is shown only for the latest. */
    private var version = 0

    private val textChanges = editor.onTextChanged(::changed)
    private val selectionChanges = editor.selectionProperty.subscribe { _ -> changed() }

    init {
        pause.setOnFinished { count() }
        count()
    }

    private fun changed() {
        version++
        pause.playFromStart()
    }

    /** Takes the text and selection now and has them counted. */
    private fun count() {
        val mine = ++version
        val text = editor.text
        val selection = editor.selection
        executor.execute {
            val result = counter.count(text, selection)
            Platform.runLater {
                if (!closed && mine == version) label.text = wordCountLabel(result, format())
            }
        }
    }

    override fun close() {
        closed = true
        pause.stop()
        textChanges.unsubscribe()
        selectionChanges.unsubscribe()
        item.close()
    }
}
