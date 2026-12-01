package dev.sluide.editors.simple.env

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.StyledRange
import javafx.beans.property.BooleanProperty
import javafx.beans.property.SimpleBooleanProperty
import javafx.scene.control.ToggleButton
import javafx.scene.control.Tooltip
import javafx.util.Subscription
import java.nio.file.Path

/**
 * Masks the values ([EnvValues]) of the `.env` file in [editor]: an overlay layer of the class
 * [ExtensibleCodeEditor.MASKED], which hides their text behind a solid bar, while the text itself stays as it is, so
 * copying, finding and saving use the real values. **Show values** at the right end of the toolbar ([showValues]) shows
 * them all; it is off whenever a view opens. Revealed are the line with the caret while the text has the focus within
 * its window, once the caret was placed (moved or typed at, so not the first line right after opening), so that
 * editing is never blind; and the lines of a find match the find bar selected. Every change of the text is masked
 * right away, not only once highlighting catches up. Placeholder files ([EnvValues.masks], e.g. `.env.example`) are not
 * masked and have no Show values; a moved file is decided again. Closing stops following the editor. FX thread.
 */
internal class EnvValueMasks(
    private val editor: ExtensibleCodeEditor,
) : AutoCloseable {
    /** Whether all values are shown. */
    val showValues: BooleanProperty = SimpleBooleanProperty(false)

    /** Whether the file's values are masked at all; not in placeholder files. */
    private var masks = masks(editor.file.value)

    private val showValuesButton =
        ToggleButton("Show values").apply {
            styleClass += "env-show-values"
            tooltip = Tooltip("Show the values of all lines, not only the one with the caret")
            selectedProperty().bindBidirectional(showValues)
            managedProperty().bind(visibleProperty())
        }

    /** The lines (0-based) whose values are shown although masked. */
    private var revealed: Set<Int> = emptySet()

    /** Whether the caret moved since the view opened. */
    private var caretPlaced = false

    private val subscriptions: List<Subscription>
    private val handles: List<AutoCloseable>

    init {
        subscriptions =
            listOf(
                editor.caretOffsetProperty.subscribe { _, _ ->
                    caretPlaced = true
                    reveal()
                },
                editor.selectionProperty.subscribe { _, _ -> reveal() },
                // The focus within the window: masking again when the app loses the focus would add nothing.
                editor.textFocusOwnerProperty.subscribe { _, _ -> reveal() },
                showValues.subscribe { _, _ -> mask() },
                editor.file.subscribe { _, file -> moved(file) },
                // Every edit, right away, once for changes made together (Replace All): inserted text takes the styles
                // around it (an undone Replace All brings the old values back unmasked), and lines shift under the
                // revealed line numbers (a deleted line).
                editor.onTextChanged {
                    revealed = revealedLines()
                    mask()
                },
            )
        handles = listOf(editor.addToolbarItems(listOf(showValuesButton), trailing = true))
        showValuesButton.isVisible = masks
        mask()
    }

    override fun close() {
        subscriptions.forEach(Subscription::unsubscribe)
        handles.forEach(AutoCloseable::close)
    }

    /** Follows the file; renamed to or from a placeholder file, its values are masked or shown from now on. */
    private fun moved(file: Path) {
        masks = masks(file)
        showValuesButton.isVisible = masks
        mask()
    }

    /** Masks and reveals the lines anew if the [revealedLines] changed. */
    private fun reveal() {
        val lines = revealedLines()
        if (lines == revealed) return
        revealed = lines
        mask()
    }

    /** Masks the values of the text but on the [revealed] lines; none while not [masks] or [showValues]. */
    private fun mask() {
        val ranges = if (!masks || showValues.get()) emptyList() else EnvValues.ranges(editor.text) { it in revealed }
        editor.overlay(
            LAYER,
            ranges.map { StyledRange(it.first, it.last + 1, ExtensibleCodeEditor.MASKED) },
            followEdits = true,
        )
    }

    private fun revealedLines(): Set<Int> {
        val lines = HashSet<Int>()
        if (caretPlaced && editor.textFocusOwnerProperty.value) lines += editor.positionOf(editor.caretOffset).line
        val selection = editor.selection
        // An empty selection is never a match.
        if (editor.isFindMatch(selection)) {
            val first = editor.positionOf(selection.start).line
            // The line the match ends on: a match ending with a line break ends on the line of the break.
            val last = editor.positionOf(selection.end - 1).line
            lines.addAll(first..last)
        }
        return lines
    }

    private companion object {
        /** The overlay layer of the masks. */
        const val LAYER = "env-values"

        fun masks(file: Path) = EnvValues.masks(file.fileName.toString())
    }
}
