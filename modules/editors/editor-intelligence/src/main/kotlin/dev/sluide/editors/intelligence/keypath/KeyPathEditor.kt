package dev.sluide.editors.intelligence.keypath

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.intelligence.KeyPathCrumb
import dev.sluide.editors.intelligence.KeyPathLookup
import dev.sluide.editors.intelligence.KeyPathPlace
import dev.sluide.editors.intelligence.KeyPathSource
import dev.sluide.editors.intelligence.binding.SourcePosition
import dev.sluide.editors.intelligence.binding.SourceRunner
import java.util.concurrent.Executor
import kotlin.time.Duration

/** What the status item shows: [place] (`null`: nothing) and whether a newer text waits for its index ([stale]). */
internal data class KeyPathShown(
    val place: KeyPathPlace?,
    val stale: Boolean,
)

/**
 * The key paths of one editor from a [KeyPathSource] (ADR 0197): indexed by a [SourceRunner] (at once, then after the
 * delay since the last change, one at a time, a result for an older text dropped), and what the status item [show]s:
 * the place at the caret, asked of the fresh index on each caret move and each result. While a newer text waits for
 * its index the last place stays, [stale], and its crumbs do not jump. FX thread, except the indexing.
 *
 * The hooks of the features built on it (copy, Go to, the preview menu): [name], [runner] (its `result`, `fresh` and
 * `runNow`), [placeAt] and [onStatusMenu]; [KeyPathEditors] finds it by editor.
 *
 * @param record records a jump from one place to another in the window's Back/Forward history.
 */
internal class KeyPathEditor(
    private val editor: ExtensibleCodeEditor,
    /** The source's name, `JSON` or `YAML`, as the menu items show it. */
    val name: String,
    source: KeyPathSource,
    executor: Executor,
    private val dispatch: (Runnable) -> Unit,
    schedule: (Duration, () -> Unit) -> AutoCloseable,
    private val record: (from: SourcePosition, to: SourcePosition) -> Unit,
    private val show: (KeyPathShown) -> Unit,
) : AutoCloseable {
    /** What a right-click on the status item opens at a screen point; nothing until a feature sets it. */
    var onStatusMenu: ((screenX: Double, screenY: Double) -> Unit)? = null

    /** What opens the Go to field; nothing until a feature sets it. Whether it opened. */
    var onGoTo: (() -> Boolean)? = null

    /** What the status item shows now. */
    var shown = KeyPathShown(null, false)
        private set

    private var closed = false
    private val caret = editor.caretOffsetProperty.subscribe { _, _ -> caretMoved() }

    /** The index of the editor's text; last, as it indexes at once and a result can arrive before the constructor ends. */
    val runner: SourceRunner<KeyPathLookup> =
        SourceRunner(
            editor,
            "$name key path",
            executor,
            dispatch,
            schedule,
            { file, text, cancelled -> source.index(file, text, cancelled) },
            { update(shown.copy(stale = true)) },
        ) { lookup -> update(KeyPathShown(lookup?.at(editor.caretOffset), false)) }

    /** The place of the node at [offset] in the editor's text; `null` where none is, or while the index is stale. */
    fun placeAt(offset: Int): KeyPathPlace? = if (runner.fresh) runner.result?.at(offset) else null

    /**
     * Moves the caret to [crumb]'s place as a navigation jump does (recorded in the history, the focus left where it
     * is); only while the index is fresh, as its offsets fit no other text. Whether it moved.
     */
    fun jump(crumb: KeyPathCrumb): Boolean {
        if (!runner.fresh) return false
        moveTo(crumb.offset)
        return true
    }

    /**
     * Moves the caret to [offset] of the fresh index's text as a navigation jump does: recorded in the history, the
     * focus left where it is.
     */
    fun moveTo(offset: Int) {
        record(positionAt(editor.caretOffset), positionAt(offset))
        editor.jumpTo(offset)
    }

    private fun positionAt(offset: Int): SourcePosition {
        val position = editor.positionOf(offset)
        return SourcePosition(editor.file.value, position.line, position.column)
    }

    /** The status item's context menu was asked for at the screen point ([screenX], [screenY]). */
    fun statusMenu(
        screenX: Double,
        screenY: Double,
    ) {
        onStatusMenu?.invoke(screenX, screenY)
    }

    /**
     * Shows the place at the caret once the event that moved it is done: the editor may tell a caret's move before the
     * change of the text it came with, when the index still looks fresh but its offsets no longer fit.
     */
    private fun caretMoved() {
        dispatch {
            if (!closed && runner.fresh) update(KeyPathShown(placeAt(editor.caretOffset), false))
        }
    }

    private fun update(next: KeyPathShown) {
        if (next == shown) return
        shown = next
        show(next)
    }

    override fun close() {
        closed = true
        caret.unsubscribe()
        runner.close()
    }
}
