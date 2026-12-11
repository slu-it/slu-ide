package dev.sluide.editors.core.code

import dev.sluide.editors.core.EditorMenuTarget
import dev.sluide.editors.core.ExtensibleCodeEditor
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.GutterColumns
import dev.sluide.editors.core.OffsetEdit
import dev.sluide.editors.core.PasteHandler
import dev.sluide.editors.core.StatusZone
import dev.sluide.editors.core.StyledRange
import dev.sluide.editors.core.TextChange
import dev.sluide.editors.core.ViewActivity
import dev.sluide.editors.core.WordCounter
import dev.sluide.editors.core.onShownParagraphsChanged
import dev.sluide.textediting.IndentStyle
import dev.sluide.textediting.LineEnding
import dev.sluide.textediting.Selection
import dev.sluide.textediting.TextEdit
import dev.sluide.textediting.TextPosition
import javafx.beans.property.ReadOnlyIntegerProperty
import javafx.beans.property.ReadOnlyIntegerWrapper
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.value.ObservableBooleanValue
import javafx.beans.value.ObservableValue
import javafx.event.Event
import javafx.event.EventHandler
import javafx.event.EventType
import javafx.geometry.Bounds
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.control.IndexRange
import javafx.scene.control.MenuItem
import javafx.scene.input.KeyCombination
import javafx.scene.input.KeyEvent
import javafx.scene.input.MouseEvent
import javafx.util.Subscription
import org.fxmisc.richtext.CodeArea
import org.fxmisc.richtext.model.TwoDimensional.Bias
import java.nio.file.Path

private val log = System.getLogger(ExtensibleCodeView::class.java.name)

/**
 * [ExtensibleCodeEditor] over [view]'s [area] showing [initialFile]; its gutter is the view's, what extensions add
 * beside it goes to [additions]. [plainText]: the view has no highlighter. FX thread.
 */
internal class ExtensibleCodeView(
    private val view: CodeView,
    private val area: CodeArea,
    initialFile: Path,
    private val additions: CodeViewAdditions,
    private val jumpScroll: JumpScroll,
    override val plainText: Boolean,
) : ExtensibleCodeEditor,
    GutterColumns by view {
    private val fileWrapper = ReadOnlyObjectWrapper(initialFile)
    private val menuItems = mutableListOf<(EditorMenuTarget) -> List<MenuItem>>()
    private val savedListeners = mutableListOf<() -> Unit>()

    /** The counter of the status line's words item: the shared word rules in plain text, none in code. */
    val wordCounters = WordCounters(if (plainText) PLAIN_WORDS else null)

    /** The view's last host until it was extended, then the host it was extended with; the no-host default first. */
    private val attachedHost = ReadOnlyObjectWrapper(super.host)

    /** The cursor over the text once an extension set one; bound, so that the area's stylesheet cannot reset it. */
    private val textCursor = SimpleObjectProperty(Cursor.TEXT)

    private val caretOffsetWrapper =
        ReadOnlyIntegerWrapper(area.caretPosition).also { offset ->
            area.caretPositionProperty().addListener { _, _, caret -> offset.set(caret) }
        }

    /**
     * Whether a key binding handled the last key press, so that the key typed it makes is consumed too: RichTextFX
     * types characters with Alt held (outside Windows), e.g. Alt+J or an Option chord on macOS.
     */
    private var typedHandled = false

    private val keyBindings =
        KeyBindings { keys, e ->
            log.log(System.Logger.Level.ERROR, "The key binding ${keys.displayText} of ${file.value} failed", e)
        }

    private val pasteHandlers =
        Handlers<PasteHandler> { _, e ->
            log.log(System.Logger.Level.ERROR, "A paste handler of ${file.value} failed", e)
        }

    /**
     * The selections that undo and redo give back around the edits applied with one; made at the first such edit, as
     * the view sets the area's undo manager after making this.
     */
    private val undoSelectionsMade = lazy { UndoSelections(area, area.undoManager) }
    private val undoSelections by undoSelectionsMade

    init {
        // Before the bindings: a new press starts unhandled.
        area.addEventFilter(KeyEvent.KEY_PRESSED) { typedHandled = false }
        // A filter, so that it comes before the input maps of the view and of RichTextFX, which are handlers.
        area.addEventFilter(KeyEvent.KEY_PRESSED) { event ->
            // No filter of the area comes before this one: a press consumed before never gets here.
            if (keyBindings.handle { it.match(event) } || pastes(event)) {
                event.consume()
                typedHandled = true
            }
        }
        area.addEventFilter(KeyEvent.KEY_TYPED) { event ->
            if (typedHandled) {
                typedHandled = false
                event.consume()
            }
        }
        area.addEventFilter(KeyEvent.KEY_RELEASED) { typedHandled = false }
        // An action that moves the focus away sends the release elsewhere.
        area.focusedProperty().addListener { _, _, focused -> if (!focused) typedHandled = false }
    }

    override val file: ObservableValue<Path> = fileWrapper.readOnlyProperty

    override val popupOwner: Node? get() = area.takeIf { it.scene != null }

    /** The view shows [to] now. */
    fun moved(to: Path) = fileWrapper.set(to)

    /** Whether the view was extended with a window's extensions, which fixes its [host]. */
    private var extended = false

    /** The view got [host]; it is the editor's [host] unless the editor was extended before. */
    fun hosted(host: FileViewHost) {
        if (!extended) attachedHost.set(host)
    }

    /** The view was extended with the extensions of a window, whose host it [hosted] last. */
    fun attached() {
        extended = true
    }

    /** The view's file was saved. */
    fun saved() {
        for (listener in savedListeners.toList()) {
            try {
                listener()
            } catch (e: Exception) {
                log.log(System.Logger.Level.ERROR, "A listener of saving ${file.value} failed", e)
            }
        }
    }

    /** The providers of the items of the context menu, in the order they were added. */
    val contextMenuItems: List<(EditorMenuTarget) -> List<MenuItem>> get() = menuItems.toList()

    override val lineCount: Int get() = area.paragraphs.size

    override fun lineText(line: Int): String = area.getText(line)

    override val shownLines: IntRange
        get() =
            if (area.visibleParagraphs.isEmpty()) {
                IntRange.EMPTY
            } else {
                area.firstVisibleParToAllParIndex()..area.lastVisibleParToAllParIndex()
            }

    override fun onShownLinesChanged(action: () -> Unit): Subscription = area.onShownParagraphsChanged(action)

    override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) {
        menuItems += items
    }

    private val previewItems = PreviewMenuProviders()

    override fun addPreviewMenuItems(items: (offset: Int, current: Boolean) -> List<MenuItem>): AutoCloseable =
        previewItems.add(items)

    /** The items the extensions added for the preview's node at [offset] of the page's text ([addPreviewMenuItems]). */
    fun previewMenuItems(
        offset: Int,
        current: Boolean,
    ): List<MenuItem> = previewItems.itemsFor(offset, current)

    override val text: String get() = area.text

    override val caretOffset: Int get() = area.caretPosition

    override val selection: IndexRange get() = area.selection

    override val selectionProperty: ObservableValue<IndexRange> = area.selectionProperty()

    override fun isFindMatch(range: IndexRange): Boolean = view.findBar.isMatch(range)

    override val textFocusOwnerProperty: ObservableValue<Boolean> =
        area
            .sceneProperty()
            .flatMap { it.focusOwnerProperty() }
            .map { it === area }
            .orElse(false)

    override fun onTextChanged(action: () -> Unit): Subscription {
        val handle = additions.textChanges.addBatch(action)
        return Subscription { handle.close() }
    }

    override fun addToolbarItems(nodes: List<Node>): AutoCloseable = additions.toolbar.add(nodes)

    override fun addToolbarItems(
        nodes: List<Node>,
        trailing: Boolean,
    ): AutoCloseable = additions.toolbar.add(nodes, trailing)

    override fun addBanner(node: Node): AutoCloseable = additions.addBanner(node)

    override fun addStatusItem(
        node: Node,
        zone: StatusZone,
    ): AutoCloseable = additions.addStatusItem(node, zone)

    override fun setWordCounter(counter: WordCounter): AutoCloseable = wordCounters.set(counter)

    override fun lock(): AutoCloseable = additions.locks.lock()

    override fun readOnlyLock(): AutoCloseable = additions.locks.readOnlyLock()

    override fun overlay(
        layer: String,
        ranges: List<StyledRange>,
    ) = additions.layers.set(layer, ranges)

    override fun overlay(
        layer: String,
        ranges: List<StyledRange>,
        followEdits: Boolean,
    ) = additions.layers.set(layer, ranges, followEdits)

    override fun reveal(
        start: Int,
        end: Int,
    ) = area.revealRange(start, end)

    override fun addStylesheet(url: String): AutoCloseable {
        area.stylesheets += url
        return AutoCloseable { area.stylesheets -= url }
    }

    override fun <T : Event> addEventFilter(
        type: EventType<T>,
        filter: EventHandler<in T>,
    ): Subscription {
        area.addEventFilter(type, filter)
        return Subscription { area.removeEventFilter(type, filter) }
    }

    override fun addActivity(activity: ObservableValue<ViewActivity>): Subscription = additions.activities.add(activity)

    override val host: FileViewHost get() = attachedHost.get()

    override val hostProperty: ObservableValue<FileViewHost> = attachedHost.readOnlyProperty

    override fun onTextChange(listener: (TextChange) -> Unit): AutoCloseable = additions.textChanges.add(listener)

    override val caretOffsetProperty: ReadOnlyIntegerProperty = caretOffsetWrapper.readOnlyProperty

    override fun moveCaret(offset: Int) {
        area.moveTo(offset.coerceIn(0, area.length))
        area.requestFollowCaret()
    }

    override fun jumpTo(offset: Int) = jumpScroll.jump(offset)

    override fun offsetAt(event: MouseEvent): Int? {
        if (area.inGutter(event.target)) return null
        val local = area.screenToLocal(event.screenX, event.screenY) ?: return null
        val character = area.hit(local.x, local.y).characterIndex
        return if (character.isPresent) character.asInt else null
    }

    override fun screenBounds(
        start: Int,
        end: Int,
    ): Bounds? {
        if (area.scene?.window?.isShowing != true) return null
        if (generateSequence<Node>(area) { it.parent }.any { !it.isVisible }) return null
        val from = start.coerceIn(0, area.length)
        val to = end.coerceIn(from, area.length)
        // Fresh cells, e.g. right after an edit.
        area.layout()
        return area.getCharacterBoundsOnScreen(from, to).orElse(null)
    }

    override fun positionOf(offset: Int): TextPosition {
        // Forward: an offset after a line break is the start of the next line, not past the end of its own.
        val position = area.offsetToPosition(offset.coerceIn(0, area.length), Bias.Forward)
        return TextPosition(position.major, position.minor)
    }

    override fun offsetOf(position: TextPosition): Int = area.offsetOf(position.line, position.column)

    override fun addKeyBinding(
        keys: KeyCombination,
        action: () -> Boolean,
    ): AutoCloseable = keyBindings.add(keys, false, action)

    override fun addKeyBinding(
        keys: KeyCombination,
        first: Boolean,
        action: () -> Boolean,
    ): AutoCloseable = keyBindings.add(keys, first, action)

    override fun addPasteHandler(handler: PasteHandler): AutoCloseable = pasteHandlers.add(handler)

    /** Asks the paste handlers before the editor pastes; whether one handled the paste. */
    fun pastedByHandler(): Boolean = pasteHandlers.handledBy { it.paste() }

    /** Whether a paste handler can paste although the clipboard holds no text. */
    fun canPasteWithoutText(): Boolean = pasteHandlers.handledBy { it.canPasteWithoutText() }

    /** Whether [event] is a paste key that a paste handler took, while the text is editable. */
    private fun pastes(event: KeyEvent): Boolean =
        area.isEditable && PASTE_KEYS.any { it.match(event) } && pastedByHandler()

    /** Where files dropped onto the text go: to the handlers of [addFileDropHandler]. */
    val fileDrop = FileDrop(area)

    override fun addFileDropHandler(handler: (files: List<Path>, offset: Int) -> Boolean): AutoCloseable =
        fileDrop.add(handler)

    override fun applyEdits(
        edits: List<OffsetEdit>,
        selection: IndexRange,
    ): Boolean {
        if (!view.canReplaceText) return false
        val sorted = normalizedEdits(edits)
        val length = area.length + sorted.sumOf { it.text.length - (it.end - it.start) }
        require(selection.start >= 0 && selection.end <= length) {
            "The selection $selection is outside the text after the edits ($length)"
        }
        val selected = Selection(selection.start, selection.end)
        if (sorted.isEmpty()) {
            area.selectRange(selected.anchor, selected.caret)
            area.requestFollowCaret()
        } else {
            val before = Selection(area.anchor, area.caretPosition)
            undoSelections.record(before, selected) { apply(sorted, selected) }
        }
        return true
    }

    /** The view's text, undo history and saved text were wiped: the remembered undo steps go too. */
    fun wiped() {
        if (undoSelectionsMade.isInitialized()) undoSelections.clear()
    }

    // Mapped, so that an extension gets no writable property: the view sets it from read-only and the locks.
    override val editableProperty: ObservableValue<Boolean> = area.editableProperty().map { it }

    override val textShownProperty: ObservableValue<Boolean> = area.sceneProperty().map { true }.orElse(false)

    override fun applyEdits(edits: List<OffsetEdit>): Boolean = applyEdits(edits, followCaret = true)

    /** [applyEdits], keeping the caret in view only if [followCaret] (`CodeEditor.applyEditsInPlace`: it does not). */
    fun applyEdits(
        edits: List<OffsetEdit>,
        followCaret: Boolean,
    ): Boolean {
        if (!view.canReplaceText) return false
        val sorted = normalizedEdits(edits)
        if (sorted.isEmpty()) return true
        val selection =
            Selection(offsetAfterEdits(area.anchor, sorted), offsetAfterEdits(area.caretPosition, sorted))
        apply(sorted, selection, followCaret)
        return true
    }

    /** [edits] sorted and checked against the text, their texts with `\n` line breaks. */
    private fun normalizedEdits(edits: List<OffsetEdit>): List<OffsetEdit> =
        // A server's \r\n never reaches the area, which holds \n line breaks (as replaceText does).
        sortedEdits(edits.map { it.copy(text = LineEnding.normalize(it.text)) }, area.length)

    /** Applies [sorted] (not empty), then selects [selection], keeping the caret in view if [followCaret]. */
    private fun apply(
        sorted: List<OffsetEdit>,
        selection: Selection,
        followCaret: Boolean = true,
    ) {
        // One multi-change: one undo step of its own, as Replace All.
        area.applyEdits(sorted.map { TextEdit(it.start, it.end, it.text, selection) }, selection, followCaret)
    }

    override val canApplyEdits: Boolean get() = view.canReplaceText

    override val indentStyle: IndentStyle get() = view.indentStyle

    override val dirty: ObservableBooleanValue get() = view.dirty

    override val savedTextProperty: ObservableValue<String> get() = view.savedTextProperty

    override fun onSaved(listener: () -> Unit): AutoCloseable {
        // A wrapper of its own, so that the same listener added twice is removed once per handle.
        val added: () -> Unit = { listener() }
        savedListeners += added
        return AutoCloseable { savedListeners.remove(added) }
    }

    override fun setTextCursor(cursor: Cursor?) {
        if (!area.cursorProperty().isBound) area.cursorProperty().bind(textCursor)
        textCursor.set(cursor ?: Cursor.TEXT)
    }
}
