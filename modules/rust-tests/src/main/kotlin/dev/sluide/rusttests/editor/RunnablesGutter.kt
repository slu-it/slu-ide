package dev.sluide.rusttests.editor

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.rusttests.RustRunnable
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.control.Tooltip
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.util.Duration
import org.kordamp.ikonli.javafx.FontIcon
import java.lang.ref.WeakReference
import java.nio.file.Path

/** The width of the ▶ column. */
private const val COLUMN_WIDTH = 14.0

/** The style class of a ▶, coloured by `rust-tests.css`. */
internal const val PLAY_STYLE_CLASS = "rust-run-icon"

/**
 * The ▶ column of one Rust editor (ADR 0217): a ▶ on each line [runnables] marks, its tooltip the menu's label; a
 * click with the primary button runs it (the gutter cell takes the press, so the caret stays). An editor's gutter
 * columns cannot be removed, so there is one for the editor's life, empty while nothing is marked. The shown rows are
 * created again only when the mark of a shown line changed. FX thread.
 */
internal class RunnablesGutter(
    editor: ExtensibleCodeEditor,
    private val runnables: EditorRunnables,
    /** Runs a runnable of the editor's file. */
    private val run: (Path, RustRunnable) -> Unit,
) : AutoCloseable {
    // Weak, and nothing else here holds the editor: the editor's runnables live in a WeakHashMap by editor, whose values
    // must not reach their keys, and they hold this gutter as their listener.
    private val editorRef = WeakReference(editor)

    private val following: AutoCloseable

    init {
        editor.addGutterColumn(COLUMN_WIDTH) { paragraph -> runnables.marks[paragraph]?.let(::playIcon) }
        following = runnables.onMarksChanged(::changed)
    }

    /** Stops following the marks (the editor is disposed); the column stays with the editor. */
    override fun close() = following.close()

    /** The marks changed from [before]: the shown rows are made again if the mark of one of them changed. */
    private fun changed(before: Map<Int, RustRunnable>) {
        val editor = editorRef.get() ?: return
        if (editor.shownLines.any { before[it] != runnables.marks[it] }) editor.refreshGutter()
    }

    private fun playIcon(runnable: RustRunnable): Node =
        FontIcon("mdi2p-play").apply {
            styleClass += PLAY_STYLE_CLASS
            cursor = Cursor.HAND
            Tooltip.install(this, Tooltip(runLabel(runnable)).apply { showDelay = Duration.millis(300.0) })
            addEventHandler(MouseEvent.MOUSE_CLICKED) { event ->
                if (event.button == MouseButton.PRIMARY) editorRef.get()?.let { run(it.file.value, runnable) }
            }
        }
}
