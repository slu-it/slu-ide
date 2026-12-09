package dev.sluide.editors.core.code

import dev.sluide.textediting.Selection
import org.fxmisc.richtext.CodeArea
import org.fxmisc.undo.UndoManager
import java.lang.ref.WeakReference

/**
 * The selections around undo steps of [area] that set one (`ExtensibleCodeEditor.applyEdits` with a selection), which
 * undo and redo restore: RichTextFX's own put the caret after the last change they apply. Undoing exactly such a step
 * selects what was selected before it, redoing it selects the selection it set; undoing or redoing any other step keeps
 * RichTextFX's caret. A step is known by the change the undo manager holds for it, by identity; it is held weakly, so
 * that a change the undo history forgets goes with the text it holds. FX thread.
 */
internal class UndoSelections(
    private val area: CodeArea,
    private val manager: UndoManager<*>,
) {
    private class Step(
        change: Any,
        val before: Selection,
        val after: Selection,
    ) {
        private val change = WeakReference(change)

        fun isOf(change: Any?) = change != null && this.change.get() === change
    }

    /** The steps recorded last, the newest at the end; older ones are forgotten. */
    private val steps = ArrayDeque<Step>()

    /**
     * The manager's next undo and redo before its running undo or redo: taken after each one and after each new change.
     * During an undo or redo the manager already answers with the moved ones (it moves before it applies the change).
     */
    private var settledUndo: Any? = null
    private var settledRedo: Any? = null

    /**
     * Runs [edit], which selects [after], and records it as an undo step from [before] if it made one: edits that
     * change nothing make none.
     */
    fun record(
        before: Selection,
        after: Selection,
        edit: () -> Unit,
    ) {
        val previous = manager.nextUndo
        edit()
        val change = manager.nextUndo?.takeIf { it !== previous } ?: return
        steps.addLast(Step(change, before, after))
        if (steps.size > MAX_STEPS) steps.removeFirst()
    }

    /** Forgets the steps, e.g. when the undo history is forgotten. */
    fun clear() {
        steps.clear()
        settledUndo = null
        settledRedo = null
    }

    init {
        // A new change outside undo and redo; the manager, which subscribed first, has taken it.
        area.multiPlainChanges().subscribe { if (!manager.isPerformingAction) settle() }
        manager.performingActionProperty().addListener { _, _, performing ->
            if (!performing) {
                // Once the undo or redo is done, after RichTextFX moved the caret.
                restore()
                settle()
            }
        }
    }

    private fun settle() {
        settledUndo = manager.nextUndo
        settledRedo = manager.nextRedo
    }

    /** Selects around the step just undone (it was the next undo and is the next redo now) or redone. */
    private fun restore() {
        val undone = settledUndo?.takeIf { it === manager.nextRedo }
        val redone = settledRedo?.takeIf { it === manager.nextUndo }
        val selection =
            steps.lastOrNull { it.isOf(undone) }?.before ?: steps.lastOrNull { it.isOf(redone) }?.after
        if (selection != null) {
            area.selectRange(selection.anchor, selection.caret)
            area.requestFollowCaret()
        }
    }

    private companion object {
        /** How many steps are remembered: the undo history keeps no more. */
        const val MAX_STEPS = UNDO_HISTORY
    }
}
