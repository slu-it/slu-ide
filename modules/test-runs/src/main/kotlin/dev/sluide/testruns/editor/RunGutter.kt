package dev.sluide.testruns.editor

import dev.sluide.editors.core.ExtensibleCodeEditor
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

/** The style class of a ▶'s box, sized by `run-gutter.css`. */
const val RUN_MARK_STYLE_CLASS = "run-mark"

/** The style class of a ▶'s triangle, coloured by `run-gutter.css`. */
private const val TRIANGLE_STYLE_CLASS = "run-mark-triangle"

/** The stylesheet of the ▶ (its size, and its colour in both themes). */
private val CSS: String =
    checkNotNull(RunGutter::class.java.getResource("run-gutter.css")) { "run-gutter.css is missing" }.toExternalForm()

/**
 * The ▶ column of one editor (ADR 0217): a ▶ on each line [marks] marks, its tooltip the mark's [label]; a click with
 * the primary button runs it (the gutter cell takes the press, so the caret stays). An editor's gutter columns cannot
 * be removed, so there is one for the editor's life, empty while nothing is marked. The shown rows are created again
 * only when the mark of a shown line changed. FX thread.
 */
class RunGutter<T : Any>(
    editor: ExtensibleCodeEditor,
    private val marks: RunMarks<T>,
    /** The tooltip of a mark. */
    private val label: (T) -> String,
    /** Runs a mark of the editor's file. */
    private val run: (Path, T) -> Unit,
) : AutoCloseable {
    // Weak: a language module keeps the marks in a WeakHashMap by editor, whose values must not reach their keys. The
    // marks' listener ([follow]) must therefore not hold this gutter: its stylesheet handle holds the editor.
    private val editorRef = WeakReference(editor)

    private val following: AutoCloseable
    private val stylesheet: AutoCloseable

    init {
        editor.addGutterColumn(COLUMN_WIDTH) { paragraph -> marks.marks[paragraph]?.let(::playIcon) }
        following = follow(editorRef, marks)
        stylesheet = editor.addStylesheet(CSS)
    }

    /** Stops following the marks and takes the stylesheet away (the editor is disposed); the column stays. */
    override fun close() {
        following.close()
        stylesheet.close()
    }

    private fun playIcon(mark: T): Node =
        // The Compose file's run mark (ComposeView.runIcon): a 7 by 9 px triangle in a 14 px box.
        StackPane(Polygon(0.0, 0.0, 7.0, 4.5, 0.0, 9.0).apply { styleClass += TRIANGLE_STYLE_CLASS }).apply {
            styleClass += RUN_MARK_STYLE_CLASS
            cursor = Cursor.HAND
            Tooltip.install(this, Tooltip(label(mark)).apply { showDelay = Duration.millis(300.0) })
            addEventHandler(MouseEvent.MOUSE_CLICKED) { event ->
                if (event.button == MouseButton.PRIMARY) editorRef.get()?.let { run(it.file.value, mark) }
            }
        }
}

/** Makes the shown rows of [editorRef]'s editor again whenever the mark of one of them changed. */
private fun <T : Any> follow(
    editorRef: WeakReference<ExtensibleCodeEditor>,
    marks: RunMarks<T>,
): AutoCloseable =
    marks.onChanged { before ->
        val editor = editorRef.get() ?: return@onChanged
        if (editor.shownLines.any { before[it] != marks.marks[it] }) editor.refreshGutter()
    }
