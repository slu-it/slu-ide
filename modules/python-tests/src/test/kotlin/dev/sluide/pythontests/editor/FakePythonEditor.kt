package dev.sluide.pythontests.editor

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.TextChange
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import javafx.scene.control.MenuItem
import javafx.util.Subscription
import java.nio.file.Path

/**
 * An [ExtensibleCodeEditor] without a view: it records gutter columns, refreshes, stylesheets and menu providers, and
 * tells its change listeners of [edit]s, as the real editor does.
 */
internal class FakePythonEditor(
    file: Path,
    var currentText: String = "",
) : ExtensibleCodeEditor {
    val fileProperty = SimpleObjectProperty(file)
    override val file: ObservableValue<Path> = fileProperty
    override val text: String get() = currentText
    override val lineCount: Int get() = currentText.split('\n').size

    override fun lineText(line: Int): String = currentText.split('\n')[line]

    override var shownLines: IntRange = 0..20

    override fun onShownLinesChanged(action: () -> Unit) = Subscription {}

    private val menuProviders = mutableListOf<(EditorMenuTarget) -> List<MenuItem>>()

    override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {
        menuProviders += items
    }

    /** The items of the context menu opened on [line]. */
    fun menuAt(line: Int): List<MenuItem> = menuProviders.flatMap { it(EditorMenuTarget(line, 0)) }

    /** The gutter columns added (they cannot be removed). */
    val gutterColumns = mutableListOf<(Int) -> Node?>()

    var gutterRefreshes = 0
        private set

    override fun addGutterColumn(
        width: Double,
        column: (paragraph: Int) -> Node?,
    ) {
        gutterColumns += column
    }

    override fun refreshGutter() {
        gutterRefreshes++
    }

    /** The stylesheets added and not yet removed. */
    val stylesheets = mutableListOf<String>()

    override fun addStylesheet(url: String): AutoCloseable {
        stylesheets += url
        return AutoCloseable { stylesheets -= url }
    }

    private val changeListeners = mutableListOf<(TextChange) -> Unit>()

    override fun onTextChange(listener: (TextChange) -> Unit): AutoCloseable {
        changeListeners += listener
        return AutoCloseable { changeListeners -= listener }
    }

    /** How many change listeners are still subscribed. */
    val changeSubscribers: Int get() = changeListeners.size

    private val saveListeners = mutableListOf<() -> Unit>()

    override fun onSaved(listener: () -> Unit): AutoCloseable {
        saveListeners += listener
        return AutoCloseable { saveListeners -= listener }
    }

    /** How many save listeners are still subscribed. */
    val saveSubscribers: Int get() = saveListeners.size

    /** The editor's file was saved. */
    fun saved() = saveListeners.toList().forEach { it() }

    /** Replaces [start, end) with [inserted] and tells the listeners. */
    fun edit(
        start: Int,
        end: Int,
        inserted: String,
    ) {
        val removed = currentText.substring(start, end)
        currentText = currentText.substring(0, start) + inserted + currentText.substring(end)
        changeListeners.toList().forEach { it(TextChange(start, removed, inserted)) }
    }
}
