package dev.sluide.games.wordguess.ui

import dev.sluide.editors.area.EditorTab
import javafx.beans.value.ObservableValue
import javafx.beans.value.ObservableValueBase
import javafx.scene.Node

/** Word Guess shown as an editor tab. */
internal class WordGuessTab(
    private val view: WordGuessView,
) : EditorTab {
    override val title: ObservableValue<String> =
        object : ObservableValueBase<String>() {
            override fun getValue() = "Word Guess"
        }
    override val tooltip: String = "Guess the five-letter word while you wait"
    override val focusOnShow: Boolean = true
    override val content: Node get() = view.node

    override fun icon(): Node? = wordGuessLogo()

    override fun dispose() = view.dispose()
}
