package dev.sluide.editors.intelligence

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.core.StatusZone
import dev.sluide.editors.core.TextChange
import dev.sluide.textediting.IndentStyle
import javafx.beans.property.ReadOnlyIntegerProperty
import javafx.beans.property.ReadOnlyIntegerWrapper
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.value.ObservableValue
import javafx.event.Event
import javafx.event.EventHandler
import javafx.event.EventType
import javafx.scene.Node
import javafx.scene.control.IndexRange
import javafx.scene.control.MenuItem
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyCombination
import javafx.scene.input.KeyEvent
import javafx.util.Subscription
import java.net.URI
import java.nio.file.Path

/**
 * An [ExtensibleCodeEditor] without a view (copied from speech's, not shared): its text changes through [edit] and
 * [batch], which tell the change listeners as the real editor does; it records banners, key bindings and filters.
 */
internal open class FakeCodeEditor(
    file: Path,
    initialText: String,
    override val host: FileViewHost = NoServicesHost,
) : ExtensibleCodeEditor {
    val fileProperty = SimpleObjectProperty(file)
    var currentText = initialText
    val banners = mutableListOf<Node>()
    val statusItems = mutableListOf<Node>()

    /** The zone each of the [statusItems] was added to. */
    val statusZones = mutableMapOf<Node, StatusZone>()
    val keyBindings = mutableListOf<KeyCombination>()

    /** The actions of the key bindings added and not yet removed, by their keys. */
    val keyActions = mutableMapOf<KeyCombination, () -> Boolean>()
    private val menuProviders = mutableListOf<(EditorMenuTarget) -> List<MenuItem>>()
    private val changeListeners = mutableListOf<(TextChange) -> Unit>()
    private val savedListeners = mutableListOf<() -> Unit>()
    private val filters = mutableListOf<Pair<EventType<*>, EventHandler<in Event>>>()

    override val file: ObservableValue<Path> = fileProperty
    override val text: String get() = currentText
    override val lineCount get() = currentText.split('\n').size
    override var shownLines: IntRange = IntRange.EMPTY

    /** The stylesheets added and not yet removed. */
    val stylesheets = mutableListOf<String>()

    /** The gutter columns added (they cannot be removed), with their widths. */
    val gutterColumns = mutableListOf<Pair<Double, (Int) -> Node?>>()

    /** How often [refreshGutter] was called. */
    var gutterRefreshes = 0
        private set

    override fun lineText(line: Int) = currentText.split('\n')[line]

    private val caretWrapper = ReadOnlyIntegerWrapper(0)

    /** The caret's offset; [moveCaret] sets it too. */
    var caret: Int
        get() = caretWrapper.get()
        set(value) = caretWrapper.set(value)

    /** The node popups hang on; `null` (no text area) by default. */
    override var popupOwner: Node? = null

    override val caretOffset: Int get() = caret
    override val caretOffsetProperty: ReadOnlyIntegerProperty get() = caretWrapper.readOnlyProperty

    /** The selection [selection] reports; empty by default. */
    var selected = IndexRange(0, 0)
    override val selection: IndexRange get() = selected

    /** The edits of each [applyEdits] call: one undo step each. */
    val appliedEdits = mutableListOf<List<OffsetEdit>>()

    /** The offsets [moveCaret] was asked for, in order. */
    val caretMoves = mutableListOf<Int>()

    override fun moveCaret(offset: Int) {
        caretMoves += offset
        caret = offset.coerceIn(0, currentText.length)
    }

    /** Types [typed] at the caret as a key would: the caret moves behind it before the listeners hear the change. */
    fun typeAtCaret(typed: String) {
        val at = caretOffset
        batch(listOf(Triple(at, at, typed)), caretAfter = at + typed.length)
    }

    /** Whether [applyEdits] changes the text; `false` makes the editor read-only. */
    var editable = true

    override val canApplyEdits: Boolean get() = editable

    /** The indent style [indentStyle] reports. */
    override var indentStyle: IndentStyle = IndentStyle.DEFAULT

    /**
     * Applies [edits] as one batch, from the last, as the real editor does: the caret moves with the text (after an
     * edit ending at or before it, behind the new text of one containing it); refused while not [editable].
     */
    override fun applyEdits(edits: List<OffsetEdit>): Boolean {
        if (!editable) return false
        appliedEdits += edits
        var newCaret = caretOffset
        for (edit in edits) {
            if (edit.end <= caretOffset) {
                newCaret += edit.text.length - (edit.end - edit.start)
            } else if (edit.start < caretOffset) {
                newCaret += edit.start + edit.text.length - caretOffset
            }
        }
        batch(edits.sortedByDescending { it.start }.map { Triple(it.start, it.end, it.text) }, caretAfter = newCaret)
        return true
    }

    override fun onShownLinesChanged(action: () -> Unit) = Subscription {}

    override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {
        menuProviders += items
    }

    override fun addGutterColumn(
        width: Double,
        column: (paragraph: Int) -> Node?,
    ) {
        gutterColumns += width to column
    }

    override fun refreshGutter() {
        gutterRefreshes++
    }

    override fun addStylesheet(url: String): AutoCloseable {
        stylesheets += url
        return AutoCloseable { stylesheets -= url }
    }

    override fun addBanner(node: Node): AutoCloseable {
        banners += node
        return AutoCloseable { banners -= node }
    }

    override fun addStatusItem(
        node: Node,
        zone: StatusZone,
    ): AutoCloseable {
        statusItems += node
        statusZones[node] = zone
        return AutoCloseable {
            statusItems -= node
            statusZones -= node
        }
    }

    override fun onTextChange(listener: (TextChange) -> Unit): AutoCloseable {
        changeListeners += listener
        return AutoCloseable { changeListeners -= listener }
    }

    override fun onSaved(listener: () -> Unit): AutoCloseable {
        savedListeners += listener
        return AutoCloseable { savedListeners -= listener }
    }

    override fun addKeyBinding(
        keys: KeyCombination,
        action: () -> Boolean,
    ): AutoCloseable {
        keyBindings += keys
        keyActions[keys] = action
        return AutoCloseable {
            keyBindings -= keys
            keyActions -= keys
        }
    }

    override fun <T : Event> addEventFilter(
        type: EventType<T>,
        filter: EventHandler<in T>,
    ): Subscription {
        @Suppress("UNCHECKED_CAST")
        val entry = type to filter as EventHandler<in Event>
        filters += entry
        return Subscription { filters -= entry }
    }

    /** The items the editor's context menu would show at [target]. */
    fun menuItems(target: EditorMenuTarget = EditorMenuTarget(0, 0)) = menuProviders.flatMap { it(target) }

    /** Types [character] at the caret as a key does: its pressed and typed events reach the filters, then the change. */
    fun typeKey(character: String) {
        fire(KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.UNDEFINED, false, false, false, false))
        fire(KeyEvent(KeyEvent.KEY_TYPED, character, "", KeyCode.UNDEFINED, false, false, false, false))
        typeAtCaret(character)
    }

    private fun fire(event: Event) =
        filters.toList().filter { it.first == event.eventType }.forEach { it.second.handle(event) }

    /** Replaces [start, end) by [inserted] and tells the listeners. */
    fun edit(
        start: Int,
        end: Int,
        inserted: String,
    ) = batch(listOf(Triple(start, end, inserted)))

    /**
     * Applies [edits] (each in the text the one before left) and only then tells each change, as the real editor tells
     * a multi-change: inside the listener the text already shows the whole batch.
     */
    fun batch(
        edits: List<Triple<Int, Int, String>>,
        caretAfter: Int? = null,
    ) {
        val changes =
            edits.map { (start, end, inserted) ->
                val removed = currentText.substring(start, end)
                currentText = currentText.substring(0, start) + inserted + currentText.substring(end)
                TextChange(start, removed, inserted)
            }
        caretAfter?.let { caret = it }
        changes.forEach { change -> changeListeners.toList().forEach { it(change) } }
    }

    /** The file was saved. */
    fun save() = savedListeners.toList().forEach { it() }

    /** How many listeners and filters are still subscribed, to see that closing removed them. */
    val subscribed: Int get() = changeListeners.size + savedListeners.size + filters.size + keyBindings.size

    /** [keyBindings] without F2 and Shift+F2, which every editor code intelligence extends keeps for good. */
    val featureKeyBindings: List<KeyCombination>
        get() = keyBindings.filter { it != NEXT_PROBLEM_KEYS && it != PREVIOUS_PROBLEM_KEYS }

    /** [subscribed] without F2 and Shift+F2. */
    val featureSubscribed: Int get() = subscribed - (keyBindings.size - featureKeyBindings.size)
}

/** A host without window services: opens nothing. */
internal object NoServicesHost : FileViewHost {
    override fun openFile(file: Path) = false

    override fun openWebPage(uri: URI) {}
}
