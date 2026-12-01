package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.KeyPathTarget

/** The Go to field as the flow sees it: a field for one query with a problem line under it. FX thread. */
internal interface GoToView {
    val isShowing: Boolean

    /**
     * Shows the field titled [title] with the focus; Enter tells [submit] the text typed. With [chordHeld] the keys
     * that opened it are still down: the characters they type, which Linux delivers after the focus moved into the
     * field, are dropped until a key is released. `false` without a place.
     */
    fun show(
        title: String,
        submit: (String) -> Unit,
        chordHeld: Boolean,
    ): Boolean

    /** Shows [text] under the field (`null` removes it); the field stays. */
    fun showProblem(text: String?)

    fun hide()
}

/**
 * Go to a key path (ADR 0197): what Enter in the field does. The query is looked up in the fresh index of the editor's
 * text (a stale one is run at once first) near the caret: a target closes the field and moves the caret there, recorded
 * in the history; nowhere keeps the field open with the message under it. FX thread.
 */
internal class KeyPathGoTo(
    private val editor: ExtensibleCodeEditor,
    private val keyPaths: KeyPathEditor,
    private val view: GoToView,
) {
    /** Counts the openings of the field and the queries sent; an answer is for the last one only. */
    private var latest = 0

    /** Opens the field, [chordHeld] while the keys that asked for it are still down; whether it opened. */
    fun open(chordHeld: Boolean = false): Boolean {
        latest++
        return view.show("Go to ${keyPaths.name} Path", ::submit, chordHeld)
    }

    private fun submit(query: String) {
        val typed = query.trim()
        if (typed.isEmpty()) return
        val mine = ++latest
        keyPaths.runner.runNow { lookup ->
            // Closed while the index was made (the user cancelled), or another query or opening came since.
            if (mine != latest || !view.isShowing) return@runNow
            if (lookup == null) {
                view.showProblem(TEXT_CHANGED)
                return@runNow
            }
            when (val target = lookup.find(typed, editor.caretOffset)) {
                is KeyPathTarget.Found -> {
                    view.hide()
                    keyPaths.moveTo(target.offset)
                }

                is KeyPathTarget.NotFound -> {
                    view.showProblem(target.message)
                }
            }
        }
    }
}

/** A [GoToView] made on first use: its controls need the FX toolkit, which an editor without a Go to need not have. */
internal class LazyGoToView(
    private val made: Lazy<GoToView>,
) : GoToView {
    override val isShowing: Boolean get() = made.isInitialized() && made.value.isShowing

    override fun show(
        title: String,
        submit: (String) -> Unit,
        chordHeld: Boolean,
    ): Boolean = made.value.show(title, submit, chordHeld)

    override fun showProblem(text: String?) {
        if (made.isInitialized()) made.value.showProblem(text)
    }

    override fun hide() {
        if (made.isInitialized()) made.value.hide()
    }
}
