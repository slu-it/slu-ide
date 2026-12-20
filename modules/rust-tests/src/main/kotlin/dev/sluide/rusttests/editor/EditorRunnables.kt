package dev.sluide.rusttests.editor

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.rusttests.RustRunnable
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
    var marks: Map<Int, RustRunnable> = emptyMap()
        private set

    private val listeners = mutableListOf<(before: Map<Int, RustRunnable>) -> Unit>()

    /** Shows [runnables] from now on; tells the listeners the marks before if the marks changed. */
    fun show(runnables: List<RustRunnable>) {
        val before = marks
        this.runnables = runnables
        marks = playMarks(runnables)
        if (marks != before) listeners.toList().forEach { it(before) }
    }

    /** Calls [listener] with the marks before whenever the [marks] changed, until the handle is closed. */
    fun onMarksChanged(listener: (before: Map<Int, RustRunnable>) -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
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
