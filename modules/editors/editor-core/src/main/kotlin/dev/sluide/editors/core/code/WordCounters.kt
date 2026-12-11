package dev.sluide.editors.core.code

import dev.sluide.editors.core.WordCountResult
import dev.sluide.editors.core.WordCounter
import dev.sluide.textediting.WordRules
import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.property.ReadOnlyObjectWrapper

/**
 * The word counter of an editor's words item (ADR 0213): the one [set] last whose handle is still open, else
 * [default] (`null`: no words item). FX thread; FX-free otherwise.
 */
internal class WordCounters(
    private val default: WordCounter?,
) {
    private val wrapper = ReadOnlyObjectWrapper(default)

    /** The counters set and not closed, oldest first; one entry per [set], so the same counter may be in twice. */
    private val entries = mutableListOf<Entry>()

    private class Entry(
        val counter: WordCounter,
    )

    /** The counter in use, `null` for none. */
    val current: ReadOnlyObjectProperty<WordCounter?> = wrapper.readOnlyProperty

    /** Uses [counter] until the handle is closed, which restores the one set before it, else [default]. */
    fun set(counter: WordCounter): AutoCloseable {
        val entry = Entry(counter)
        entries += entry
        showCurrent()
        return AutoCloseable {
            entries -= entry
            showCurrent()
        }
    }

    private fun showCurrent() = wrapper.set(entries.lastOrNull()?.counter ?: default)
}

/** The words of a plain text and of its selection, by the shared [WordRules]. */
internal val PLAIN_WORDS =
    WordCounter { text, selection ->
        val selected = text.subSequence(selection.start, selection.end).takeIf { it.isNotEmpty() }
        WordCountResult(WordRules.count(text), selected?.let(WordRules::count))
    }
