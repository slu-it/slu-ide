package dev.sluide.rusttests.editor

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.rusttests.RustRunnable
import dev.sluide.testruns.editor.RunMarks
import java.util.WeakHashMap

/**
 * The runnables one Rust editor shows (ADR 0217): set by its binding's [RunnablesFeature] from rust-analyzer's answers,
 * read by its gutter's ▶ and its context menu. Empty while rust-analyzer does not serve the file. FX thread.
 */
internal class EditorRunnables {
    /** The last answer's runnables, whole-file ones included. */
    var runnables: List<RustRunnable> = emptyList()
        private set

    /** The ▶ of each line ([playMarks]). */
    val marks = RunMarks<RustRunnable>()

    /** Shows [runnables] from now on, their ▶ included. */
    fun show(runnables: List<RustRunnable>) {
        this.runnables = runnables
        marks.marks = playMarks(runnables)
    }
}

/**
 * The [EditorRunnables] of one window's Rust editors, made on first use by whichever comes first, the editor's
 * extension or its binding's feature, so both see the same. Weak by editor: a disposed editor's are dropped with it.
 */
internal class RustEditors {
    private val byEditor = WeakHashMap<ExtensibleCodeEditor, EditorRunnables>()

    /** The runnables of [editor]. */
    fun of(editor: ExtensibleCodeEditor): EditorRunnables = byEditor.getOrPut(editor) { EditorRunnables() }
}
