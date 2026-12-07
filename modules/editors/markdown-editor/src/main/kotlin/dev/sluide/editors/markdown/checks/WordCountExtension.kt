package dev.sluide.editors.markdown.checks

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.core.CodeEditorExtension
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.markdown.editing.isMarkdownSource
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.scene.control.Label
import javafx.util.Duration.millis
import java.text.NumberFormat
import java.util.concurrent.Executor
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

private val STYLESHEET =
    checkNotNull(WordCountStatus::class.java.getResource("/dev/sluide/editors/markdown/word-count.css"))
        .toExternalForm()

/**
 * The word count of Markdown sources (`.md`, `.markdown`, `.mdx`) as a status item below the text (ADR 0206, ADR 0151):
 * each editor gets a [WordCountStatus] that is counted [debounce] after the text or the selection last changed, by
 * [executor] (one thread; the default is a named one, ADR 0060), labelled with [format]'s digit grouping.
 */
internal class WordCountExtension(
    private val debounce: Duration = 300.milliseconds,
    private val executor: Executor = NamedThreads.single("markdown-word-count"),
    private val format: () -> NumberFormat = { NumberFormat.getIntegerInstance() },
) : CodeEditorExtension {
    override fun extend(editor: ExtensibleCodeEditor): AutoCloseable? =
        if (isMarkdownSource(
                editor.file.value.toString(),
            )
        ) {
            WordCountStatus(editor, debounce, executor, format)
        } else {
            null
        }
}

/**
 * The status item of one editor: a label with the words of the editor's text, or "N of M words" while text is
 * selected. The text and selection are read on the FX thread when the [debounce] after the last change is over; the
 * words are counted by [executor] (a task at a time: it keeps the count of the last text), and the label is set back
 * on the FX thread, unless the text or selection changed meanwhile (the change counts again) or the status was closed.
 * Counted at once at the start. Closing removes the item, the pending count and the listeners. FX thread, except the
 * counting.
 */
private class WordCountStatus(
    private val editor: ExtensibleCodeEditor,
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

    /** The words of [countedText], kept for the next count of the same text (a changed selection). Executor only. */
    private var countedText: String? = null
    private var countedWords = 0

    private val textChanges = editor.onTextChanged(::changed)
    private val selectionChanges = editor.selectionProperty.subscribe { _ -> changed() }

    init {
        pause.setOnFinished { count() }
        count()
    }

    private fun changed() {
        if (closed) return
        version++
        pause.playFromStart()
    }

    /** Takes the text and selection now and has them counted. */
    private fun count() {
        val mine = ++version
        val text = editor.text
        val selection = editor.selection
        executor.execute {
            val words = wordsOf(text)
            val selected = WordCount.selectedWords(text, selection)
            Platform.runLater {
                if (!closed && mine == version) label.text = WordCount.label(words, selected, format())
            }
        }
    }

    private fun wordsOf(text: String): Int {
        if (text != countedText) {
            countedWords = WordCount.words(text)
            countedText = text
        }
        return countedWords
    }

    override fun close() {
        closed = true
        pause.stop()
        textChanges.unsubscribe()
        selectionChanges.unsubscribe()
        item.close()
    }
}
