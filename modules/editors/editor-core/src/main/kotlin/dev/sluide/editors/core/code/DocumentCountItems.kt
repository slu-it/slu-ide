package dev.sluide.editors.core.code

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.editors.core.StatusMetric
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.scene.control.Tooltip
import javafx.util.Duration.millis
import javafx.util.Subscription
import org.fxmisc.richtext.CodeArea
import java.text.NumberFormat
import java.time.Duration
import java.util.Locale
import java.util.concurrent.Executor

/** How long the text and the selection rest before the words and the size are counted again. */
internal val COUNT_PAUSE: Duration = Duration.ofMillis(300)

/** The one thread counting the words and sizes of all views (ADR 0060, 0213); started on the first count. */
private val COUNTING: Executor by lazy { NamedThreads.single("status-line-count") }

/**
 * The words and size items of a file editor's status line (ADR 0213). [area]'s text, its selection, the [format] it
 * is saved in and the counter of [counters] are taken on the FX thread when [pause] has passed since the last change of
 * one of them, counted on [executor] ([countDocument]) and shown through [dispatch], unless something changed
 * meanwhile. Counted at once when attached; the items take no room until the first count is shown. The words item
 * shows only while there is a counter. FX thread.
 */
internal class DocumentCountItems(
    private val area: CodeArea,
    private val format: SavedFormat,
    private val counters: WordCounters,
    pause: Duration = COUNT_PAUSE,
    private val executor: Executor = COUNTING,
    private val dispatch: (Runnable) -> Unit = Platform::runLater,
    private val locale: Locale = Locale.getDefault(Locale.Category.FORMAT),
) {
    private val words = statusMetric("status-words")
    private val size = statusMetric("status-size").apply { tooltip = Tooltip() }
    private val grouping = NumberFormat.getIntegerInstance(locale)
    private val pause = PauseTransition(millis(pause.toMillis().toDouble())).apply { setOnFinished { count() } }
    private val latest = LatestCount(executor, dispatch, ::countDocument, ::show)

    /** The line the items are in once attached. */
    private var line: StatusLine? = null

    /** The size item's place in the [line] from the first count on: until then it takes no room. */
    private var sizeShown: AutoCloseable? = null

    /** The words item's place in the [line] while it is shown. */
    private var wordsShown: AutoCloseable? = null

    /**
     * Shows the items in [line] and keeps them current, following the text through [textChanged], until the returned
     * subscription is unsubscribed, which also drops a pending count.
     */
    fun attach(
        line: StatusLine,
        textChanged: (() -> Unit) -> AutoCloseable,
    ): Subscription {
        this.line = line
        val textChanges = textChanged(::changed)
        // Changes only (old and new): a subscriber of the value alone would be called at once. A caret move without a
        // selection changes no count: only a selection made, changed or ended counts again.
        val follows =
            listOf(
                area.selectionProperty().subscribe { old, new -> if (old.length > 0 || new.length > 0) changed() },
                format.lineEndingProperty.subscribe { _, _ -> changed() },
                format.encodingProperty.subscribe { _, _ -> changed() },
                counters.current.subscribe { _, _ -> changed() },
            )
        count()
        return Subscription {
            latest.close()
            pause.stop()
            sizeShown?.close()
            wordsShown?.close()
            textChanges.close()
            follows.forEach(Subscription::unsubscribe)
        }
    }

    /** Something counted changed: counts again once [pause] passed without another change. */
    private fun changed() {
        latest.changed()
        pause.playFromStart()
    }

    /** Takes what is counted now and has it counted. */
    private fun count() {
        val snapshot =
            CountSnapshot(
                area.text,
                area.selection,
                format.textEncoding,
                format.lineEnding,
                format.encodingProperty.get() != null,
                counters.current.get(),
            )
        latest.count(snapshot)
    }

    private fun show(counts: DocumentCounts) {
        size.text = sizeLabel(counts.bytes, locale)
        size.tooltip.text = sizeTooltip(counts.bytes, counts.valid, grouping)
        if (sizeShown == null) sizeShown = line?.putMetric(StatusMetric.SIZE, size)
        val result = counts.words
        if (result == null) {
            wordsShown?.close()
            wordsShown = null
        } else {
            words.text = wordsLabel(result, grouping)
            if (wordsShown == null) wordsShown = line?.putMetric(StatusMetric.WORDS, words)
        }
    }
}
