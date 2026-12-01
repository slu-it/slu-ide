package dev.sluide.editors.simple.ignore

import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.simple.IgnoreRuleEffects
import javafx.scene.Node
import javafx.scene.control.Tooltip
import javafx.scene.layout.Region
import javafx.util.Subscription

/**
 * A dot beside each pattern line of the `.gitignore` in [editor] that tells whether the line has an effect
 * ([IgnoreRuleDots], ADR 0080), from the window's [IgnoreRuleEffects], looked up through the editor's host once it has
 * one; without that service, or while git does not know, there are no dots. The text is unchanged. The effects describe
 * the saved text; while edited, the dots of unchanged lines move along and edited or new lines have none until the next
 * save. Renamed to another name than `.gitignore`, the editor has no dots any more. Closing stops looking them up. FX
 * thread.
 */
internal class GitignoreDots(
    private val editor: ExtensibleCodeEditor,
) : AutoCloseable {
    private val tracker =
        IgnoreDotsTracker(
            editor.file.value,
            savedText = { editor.savedTextProperty.value },
            text = { editor.text },
            serviceOf = { editor.host.windowService(IgnoreRuleEffects::class.java) },
            onChanged = editor::refreshGutter,
        )

    private val subscriptions: List<Subscription>

    init {
        editor.addGutterColumn(CELL, ::column)
        subscriptions =
            listOf(
                editor.savedTextProperty.subscribe { _, _ -> tracker.lookUp() },
                editor.onTextChanged { tracker.recompute() },
                editor.hostProperty.subscribe { _, _ ->
                    tracker.connect()
                    tracker.lookUp()
                },
                editor.file.subscribe { _, file -> tracker.moved(file) },
            )
    }

    override fun close() {
        subscriptions.forEach(Subscription::unsubscribe)
        tracker.dispose()
    }

    /** The dot of a line, none for other lines; the gutter column's width keeps the text aligned. */
    private fun column(paragraph: Int): Node? {
        // While the effects are not known, the tracker has no dots.
        val dot = tracker.dotOf(paragraph) ?: return null
        return Region().apply {
            styleClass += "ignore-rule-mark"
            styleClass += dot.kind.styleClass
            // The column's cell stretches it up to this size.
            setMaxSize(MARK, MARK)
            Tooltip.install(this, Tooltip(dot.tooltip))
        }
    }

    private companion object {
        const val MARK = 7.0
        const val CELL = 14.0
    }
}
