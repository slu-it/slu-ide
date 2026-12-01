package dev.sluide.editors.intelligence.diagnostics

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.NEXT_PROBLEM_KEYS
import dev.sluide.editors.intelligence.PREVIOUS_PROBLEM_KEYS
import dev.sluide.editors.intelligence.ui.CaretNote

/** The start offsets of the problems (errors and warnings) among [diagnostics], ascending, one per offset. */
internal fun problemStarts(diagnostics: List<PlacedDiagnostic>): List<Int> =
    diagnostics
        .filter { it.severity.rank >= Severity.WARNING.rank }
        .map { it.start }
        .distinct()
        .sorted()

/**
 * The start of the problem F2 ([forward]) or Shift+F2 goes to from [caret]: the first of [starts] (ascending) after
 * it, else the first; backward the last before it, else the last. `null` without problems.
 */
internal fun nextProblem(
    starts: List<Int>,
    caret: Int,
    forward: Boolean,
): Int? =
    if (forward) {
        starts.firstOrNull { it > caret } ?: starts.firstOrNull()
    } else {
        starts.lastOrNull { it < caret } ?: starts.lastOrNull()
    }

/**
 * Next and Previous Problem of one editor (ADR 0196): F2 and Shift+F2 move the caret over the errors and warnings its
 * diagnostics owner shows and open the hover there; without any a note says so. Without an owner the keys are not
 * taken. FX thread.
 *
 * @param showNote shows a note at an offset of the editor; by default a [CaretNote], made on first use.
 */
internal class ProblemNavigation(
    private val editor: ExtensibleCodeEditor,
    private val showNote: ((offset: Int, text: String) -> Unit)? = null,
) : AutoCloseable {
    private var note: CaretNote? = null
    private val handles =
        listOf(
            editor.addKeyBinding(NEXT_PROBLEM_KEYS) { next() },
            editor.addKeyBinding(PREVIOUS_PROBLEM_KEYS) { previous() },
        )

    /** Whether the editor has a diagnostics owner now. */
    val hasOwner: Boolean get() = EditorDiagnostics.ownerOf(editor) != null

    /** Moves to the next problem and opens its hover, or notes there is none; `false` without an owner. */
    fun next(): Boolean = go(true)

    /** As [next], to the previous one. */
    fun previous(): Boolean = go(false)

    private fun go(forward: Boolean): Boolean {
        val owner = EditorDiagnostics.ownerOf(editor) ?: return false
        val caret = editor.caretOffset
        val target = nextProblem(problemStarts(owner.diagnostics()), caret, forward)
        if (target == null) {
            note(caret, "No problems shown in this file")
            return true
        }
        editor.jumpTo(target)
        EditorDiagnostics.showHoverAt(editor, target)
        return true
    }

    private fun note(
        offset: Int,
        text: String,
    ) {
        val show = showNote
        if (show != null) return show(offset, text)
        (note ?: CaretNote(editor).also { note = it }).show(offset, text)
    }

    override fun close() {
        handles.forEach { it.close() }
        note?.close()
    }
}
