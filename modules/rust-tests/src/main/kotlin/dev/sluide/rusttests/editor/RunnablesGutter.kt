package dev.sluide.rusttests.editor

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.rusttests.RustRunnable
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.control.Tooltip
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.StackPane
import javafx.scene.shape.Polygon
import javafx.util.Duration
import java.lang.ref.WeakReference
import java.nio.file.Path

/** The width of the ▶ column, as the Compose file's run column. */
private const val COLUMN_WIDTH = 16.0

/** The style class of a ▶'s box, sized by `rust-tests.css`. */
internal const val PLAY_STYLE_CLASS = "rust-run-icon"

/** The style class of a ▶'s triangle, coloured by `rust-tests.css`. */
private const val TRIANGLE_STYLE_CLASS = "rust-run-triangle"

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
        // The Compose file's run mark (ComposeView.runIcon): a 7 by 9 px triangle in a 14 px box.
        StackPane(Polygon(0.0, 0.0, 7.0, 4.5, 0.0, 9.0).apply { styleClass += TRIANGLE_STYLE_CLASS }).apply {
            styleClass += PLAY_STYLE_CLASS
            cursor = Cursor.HAND
            Tooltip.install(this, Tooltip(runLabel(runnable)).apply { showDelay = Duration.millis(300.0) })
            addEventHandler(MouseEvent.MOUSE_CLICKED) { event ->
                if (event.button == MouseButton.PRIMARY) editorRef.get()?.let { run(it.file.value, runnable) }
            }
        }
}
