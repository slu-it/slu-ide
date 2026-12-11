package dev.sluide.editors.core

import dev.sluide.editors.core.code.CodeView
import dev.sluide.editors.core.code.TextAreaEditor
import dev.sluide.editors.core.code.codeStyleSpans
import dev.sluide.editors.core.code.installMacTextKeys
import dev.sluide.editors.core.code.onMac
import dev.sluide.editors.core.code.withinSpanBudget
import dev.sluide.textediting.CommentSyntax
import javafx.beans.property.BooleanProperty
import javafx.beans.value.ObservableValue
import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.geometry.Bounds
import javafx.scene.Node
import javafx.scene.control.IndexRange
import javafx.scene.control.MenuItem
import javafx.util.Subscription
import org.fxmisc.flowless.VirtualizedScrollPane
import org.fxmisc.richtext.CodeArea
import org.fxmisc.richtext.LineNumberFactory
import java.nio.file.Path

/**
 * The editable code view of the code viewers, for views of other modules that embed it (e.g. the HTTP client's): line
 * numbers, change markers and further [gutter columns][GutterColumns], undo, saving, changes on disk and background
 * highlighting as described for code views (ADR 0020). Create it with [CodeEditors.open].
 */
interface CodeEditor :
    EditableFileView,
    TextEditableView,
    GutterColumns {
    /** The current text with `\n` line breaks, unsaved changes included. */
    override val text: String

    /** The text as it changes, with each edit; listeners run on the FX thread. */
    val textProperty: ObservableValue<String>

    /** The line (0-based) the caret is on. */
    val caretLine: Int

    /** Moves the caret to the start of [line] (0-based) and scrolls it into view. */
    fun moveCaretTo(line: Int)

    /** The selected range [start, end) of [text]; empty at the caret when nothing is selected. */
    val selection: IndexRange

    /**
     * Shows [node] as a banner above the text, below the find bar and the view's own banners, until the handle is
     * closed, as an extension's [ExtensibleCodeEditor.addBanner] does; for the banners of an embedding view. FX thread.
     */
    fun addBanner(node: Node): AutoCloseable

    /**
     * The text as last read from or saved to the file, `\n` line breaks, without unsaved changes: what a preview of
     * the file shows.
     */
    val savedText: String

    /**
     * [savedText] as it changes: when the file is saved or read again, or the user keeps the unsaved text over the
     * file's new one, which then counts as saved. Listeners run on the FX thread.
     */
    val savedTextProperty: ObservableValue<String>

    /** [caretLine] as it changes; listeners run on the FX thread. */
    val caretLineProperty: ObservableValue<Int>

    /** The first line (0-based) shown at the top, or -1 while the editor shows no line. */
    val topLine: Int

    /**
     * Calls [action] on the FX thread whenever the shown lines change: when the editor scrolls, is resized or is shown
     * again (e.g. its tab selected), or a shown line is edited. Unsubscribing stops it.
     */
    fun onShownLinesChanged(action: () -> Unit): Subscription

    /**
     * Calls [action] on the FX thread on every change of the text, without building the text as [textProperty]'s
     * listeners do; cheap enough for big files. Unsubscribing stops it.
     */
    fun onTextChanged(action: () -> Unit): Subscription

    /** Moves the caret to the start of [line] (0-based, kept within the text) and scrolls that line to the top. */
    fun showLineAtTop(line: Int)

    /**
     * Applies [edits] as [ExtensibleCodeEditor.applyEdits] does (one undo step, caret and selection moving with the
     * text), but scrolls nowhere: the caret stays out of view if it was, e.g. for an edit made in a rendered view of
     * the text that must not move what the user looks at in the source. Returns `false` and changes nothing unless the
     * text [can be replaced][canReplaceText]; throws [IllegalArgumentException] for edits outside the text or
     * overlapping. FX thread.
     */
    fun applyEditsInPlace(edits: List<OffsetEdit>): Boolean

    /**
     * Adds items of the view that embeds this editor to its context menu, in the order added together with those of
     * the window's [CodeEditorExtensions]: [items] is asked each time the menu shows, for where it was opened
     * (ADR 0108, 0116).
     */
    fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>)

    /**
     * The items the window's [CodeEditorExtensions] added for the node of the rendered view of the text that starts at
     * [offset] of the page's text, which [current] says is the editor's ([ExtensibleCodeEditor.addPreviewMenuItems]),
     * in the order added; the embedding preview asks them when the user right-clicks a node and shows them in a menu.
     */
    fun previewMenuItems(
        offset: Int,
        current: Boolean,
    ): List<MenuItem>

    /**
     * The toolbar items the window's [CodeEditorExtensions] added ([ExtensibleCodeEditor.addToolbarItems]), read-only,
     * in the order added; an item goes when its handle is closed. The embedding view places them in its own toolbar:
     * this editor shows no toolbar. Likewise, the editor's [activity] (what its extensions add with
     * [ExtensibleCodeEditor.addActivity]) shows on no tab by itself: the embedding view shows it in its own activity,
     * combined with what it does itself.
     */
    val toolbarItems: ObservableList<Node>

    /**
     * The Soft Wrap toggle of this editor (ADR 0130): pressed while its long lines wrap, which follows the window's
     * [SoftWrap] once the editor has a [host]. An embedding view places it first in its own toolbar, before its own left
     * controls, and hides it while the source side is hidden; the editor never sets its visibility.
     */
    val softWrapButton: Node

    /**
     * Calls [listener] on the FX thread after every change of the ranges of an overlay layer that the window's
     * [CodeEditorExtensions] set ([ExtensibleCodeEditor.overlay]): with the layer's name and its new ranges (clamped to
     * the text), none when it was cleared, also by an edit or a reload; a following layer's moved ranges too. The
     * embedding view can show the layers elsewhere, e.g. in a rendered preview of the text. Unsubscribing stops it.
     */
    fun addOverlayListener(listener: (layer: String, ranges: List<StyledRange>) -> Unit): Subscription

    /**
     * Replaces the text with an empty one, forgets the undo history, makes the saved text empty (so the editor is clean
     * and change markers have nothing to show) and clears the find bar's query and matches. FX thread; doing it again
     * changes nothing.
     */
    override fun wipe()

    /**
     * Where files dropped onto the text go ([ExtensibleCodeEditor.addFileDropHandler]): an embedding view returns it
     * from its own [FileView.fileDrop] where the text shows. It takes drops only while a handler is added and the text
     * is editable.
     */
    override val fileDrop: FileDropTarget

    /**
     * The status line below the text (ADR 0213): caret position, characters, lines and the items of the window's
     * [CodeEditorExtensions], shown once the editor has a [host]. An editor opened with `ownStatusLine` shows it at
     * its bottom, and nothing else may place it; one opened with `ownStatusLine = false` leaves it to the embedding view
     * to place, e.g. under the whole view.
     */
    val statusLine: Node

    /** Whether the [statusLine] shows the caret position (true by default); an embedding view hides it with the text. */
    val statusLineCaretShown: BooleanProperty
}

/** A read-only text with line numbers, highlighted like code views, e.g. the body of an HTTP response. */
interface CodeDisplay {
    val node: Node

    /** The text shown. */
    val text: String

    /**
     * Shows [text] from its start, highlighted by [highlighter] (plain without one). Texts longer than
     * [CodeEditors.HIGHLIGHT_LIMIT] are not highlighted, which would hold up the FX thread.
     */
    fun show(
        text: String,
        highlighter: SyntaxHighlighter?,
    )
}

/**
 * An editor of a text in memory, e.g. a field of a dialog: code-view keys, undo and highlighting, no file. The font is
 * inherited from [node], so the caller sets the editor font if wanted: `node.styleProperty()` bound to
 * `FontSettings.font(FontArea.EDITOR)` mapped with `FontSpec::toCss`, as `EditorArea` does for file views.
 */
interface TextEditor {
    val node: Node

    /** The current text with `\n` line breaks. */
    val text: String

    /** The text as it changes, with each edit; listeners run on the FX thread. */
    val textProperty: ObservableValue<String>

    /** Gives the text area the keyboard focus. */
    fun focus()

    /**
     * Replaces the whole text, as one undo step; the caret keeps its offset (or goes to the end) and the first shown
     * line stays at the top. Call on the FX thread.
     */
    fun replaceText(text: String)

    /** Highlights the text (plain without one); setting another one highlights it again. Use on the FX thread. */
    var highlighter: SyntaxHighlighter?

    /**
     * Selects the character at [offset] (kept within the text), or places the caret at the end when [offset] is
     * there, scrolls it into view and focuses the editor. Call on the FX thread.
     */
    fun select(offset: Int)

    /**
     * Marks the character at [offset] as an error with a wavy red underline over its highlighting (the last character
     * when [offset] is at or past the end, the one before a line break); `null` removes the mark, as does the next
     * edit. Call on the FX thread.
     */
    fun markError(offset: Int?)

    /** Whether the user can change the text; false = read-only (caret moves, selection and copy still work). FX thread. */
    var editable: Boolean

    /**
     * Overlays style classes on character ranges, drawn over the highlighter's styles (and the error mark); replaces
     * the previous overlay; an empty list removes it. Ranges are clamped to the text; overlapping ranges add both
     * classes. Kept until the next [overlay] call, an edit or [replaceText], which clear it. The class names must differ
     * from the highlighter's and from `text-error`: they are removed by name. Call on the FX thread.
     */
    fun overlay(ranges: List<StyledRange>)

    /**
     * Scrolls [start, end) into view without moving the caret or the selection and without focusing. The start is
     * always shown, the end too when both fit the viewport. Call on the FX thread.
     */
    fun reveal(
        start: Int,
        end: Int,
    )

    /** The selected range [start, end); empty at the caret when nothing is selected. Call on the FX thread. */
    val selection: IndexRange

    /** The caret's offset in [text]. Call on the FX thread. */
    val caretOffset: Int

    /** The caret offset as it moves; listeners run on the FX thread. One [replace] may fire it twice. */
    val caretOffsetProperty: ObservableValue<Int>

    /**
     * The caret's bounds on screen (for placing a popup below it), or null when the editor is not really shown (not in
     * a showing window, it or an ancestor invisible) or the caret is scrolled away. Call on the FX thread.
     */
    fun caretScreenBounds(): Bounds?

    /**
     * Replaces [start, end) with [text] as one undo step and puts the caret after the inserted text; no focus change.
     * Out-of-range bounds are clamped and a reversed range becomes an insert at [start]. Call on the FX thread.
     */
    fun replace(
        start: Int,
        end: Int,
        text: String,
    )

    /** Selects [start, end) (kept within the text) and scrolls it into view; no focus change. Call on the FX thread. */
    fun selectRange(
        start: Int,
        end: Int,
    )

    /** Selects the whole text with the caret at its start (the view shows the beginning); no focus change. FX thread. */
    fun selectAll()
}

/** A character range [start, end) to which [styleClass] is added, see [TextEditor.overlay]. */
data class StyledRange(
    val start: Int,
    val end: Int,
    val styleClass: String,
)

/** Creates [CodeEditor]s and [CodeDisplay]s. */
object CodeEditors {
    /** Longer texts are shown plain by a [CodeDisplay]. */
    const val HIGHLIGHT_LIMIT = 1 shl 20

    /**
     * An editor of [file] highlighted by [highlighter] (plain text without one), whose Shortcut+/ comments lines with
     * [lineComment] (e.g. `#`), or wraps them in [blockComment] (e.g. `/*` and `*/`) without one; with neither, lines
     * cannot be commented. It reads and saves [content], the file on disk by default; other content makes [file] a
     * virtual path, never read, written or checked for existence ([ContentFileViewer]). With [ownStatusLine], the editor
     * shows its [CodeEditor.statusLine] at its bottom; without, the embedding view places it. Call on the FX thread.
     */
    fun open(
        file: Path,
        highlighter: SyntaxHighlighter?,
        lineComment: String? = null,
        blockComment: Pair<String, String>? = null,
        content: FileContent = DiskContent(file),
        ownStatusLine: Boolean = true,
    ): CodeEditor =
        CodeViewEditor(
            CodeView(
                file,
                highlighter,
                CommentSyntax(lineComment, blockComment),
                content = content,
                ownStatusLine = ownStatusLine,
            ),
        )

    /** An editor of [text], highlighted by [highlighter] (plain without one). Call on the FX thread. */
    fun text(
        text: String,
        highlighter: SyntaxHighlighter?,
        lineComment: String? = null,
        blockComment: Pair<String, String>? = null,
    ): TextEditor = AreaTextEditor(TextAreaEditor(text, highlighter, CommentSyntax(lineComment, blockComment)))

    /** An empty display. Call on the FX thread. */
    fun display(): CodeDisplay = AreaDisplay()
}

private class AreaTextEditor(
    private val editor: TextAreaEditor,
) : TextEditor {
    override val node: Node get() = editor.node
    override val text: String get() = editor.text
    override val textProperty: ObservableValue<String> get() = editor.textProperty

    override fun focus() = editor.focus()

    override fun replaceText(text: String) = editor.replaceText(text)

    override var highlighter: SyntaxHighlighter?
        get() = editor.highlighter
        set(value) {
            editor.highlighter = value
        }

    override fun select(offset: Int) = editor.select(offset)

    override fun markError(offset: Int?) = editor.markError(offset)

    override var editable: Boolean
        get() = editor.editable
        set(value) {
            editor.editable = value
        }

    override fun overlay(ranges: List<StyledRange>) = editor.overlay(ranges)

    override fun reveal(
        start: Int,
        end: Int,
    ) = editor.reveal(start, end)

    override val selection: IndexRange get() = editor.selection
    override val caretOffset: Int get() = editor.caretOffset
    override val caretOffsetProperty: ObservableValue<Int> get() = editor.caretOffsetProperty

    override fun caretScreenBounds(): Bounds? = editor.caretScreenBounds()

    override fun replace(
        start: Int,
        end: Int,
        text: String,
    ) = editor.replace(start, end, text)

    override fun selectRange(
        start: Int,
        end: Int,
    ) = editor.selectRange(start, end)

    override fun selectAll() = editor.selectAll()
}

internal class AreaDisplay(
    macKeys: Boolean = onMac,
) : CodeDisplay {
    private val area =
        CodeArea().apply {
            isEditable = false
            installMacTextKeys(this, macKeys)
            paragraphGraphicFactory = LineNumberFactory.get(this)
        }

    override val node: Node =
        VirtualizedScrollPane(area).apply {
            styleClass += "code-view"
            stylesheets +=
                checkNotNull(CodeView::class.java.getResource("/dev/sluide/editors/core/syntax.css")).toExternalForm()
        }

    override val text: String get() = area.text

    override fun show(
        text: String,
        highlighter: SyntaxHighlighter?,
    ) {
        area.replaceText(text)
        if (highlighter != null && text.isNotEmpty() && text.length <= CodeEditors.HIGHLIGHT_LIMIT) {
            area.setStyleSpans(0, area.content.withinSpanBudget(0, codeStyleSpans(area.text, highlighter)).second)
        }
        area.moveTo(0)
        area.requestFollowCaret()
    }
}

/**
 * A viewer showing files as text, e.g. in a [CodeEditor], whose changes the IDE can therefore mark and show side by
 * side ([FileViewers.openDiff]), with [sourceHighlighter] (plain text if `null`).
 */
interface SourceFileViewer : FileViewer {
    val sourceHighlighter: SyntaxHighlighter?
}

/** Calls [action] whenever the visible paragraphs change, including edits of them. Unsubscribing stops it. */
internal fun CodeArea.onShownParagraphsChanged(action: () -> Unit): Subscription {
    val listener = ListChangeListener<Any?> { action() }
    visibleParagraphs.addListener(listener)
    return Subscription { visibleParagraphs.removeListener(listener) }
}

private class CodeViewEditor(
    private val view: CodeView,
) : CodeEditor,
    EditableFileView by view,
    GutterColumns by view {
    override val text: String get() = view.area.text

    override val textProperty: ObservableValue<String> get() = view.area.textProperty()

    override val caretLine: Int get() = view.area.currentParagraph

    override val selection: IndexRange get() = view.area.selection

    override fun addBanner(node: Node): AutoCloseable = view.extensible.addBanner(node)

    override val canReplaceText: Boolean get() = view.canReplaceText

    override val toolbarItems: ObservableList<Node> get() = view.toolbarItems

    override val softWrapButton: Node get() = view.softWrapButton

    override fun addOverlayListener(listener: (layer: String, ranges: List<StyledRange>) -> Unit): Subscription =
        view.addOverlayListener(listener)

    override fun replaceText(text: String): Boolean = view.replaceText(text)

    override fun moveCaretTo(line: Int) {
        view.area.moveTo(line.coerceIn(0, view.area.paragraphs.size - 1), 0)
        view.area.requestFollowCaret()
    }

    override val savedText: String get() = view.savedText

    override val savedTextProperty: ObservableValue<String> get() = view.savedTextProperty

    override val caretLineProperty: ObservableValue<Int> get() = view.area.currentParagraphProperty()

    override val topLine: Int
        get() = if (view.area.visibleParagraphs.isEmpty()) -1 else view.area.firstVisibleParToAllParIndex()

    override fun onShownLinesChanged(action: () -> Unit): Subscription = view.area.onShownParagraphsChanged(action)

    override fun onTextChanged(action: () -> Unit): Subscription = view.extensible.onTextChanged(action)

    override fun applyEditsInPlace(edits: List<OffsetEdit>): Boolean =
        view.extensible.applyEdits(edits, followCaret = false)

    override fun showLineAtTop(line: Int) {
        val shown = line.coerceIn(0, view.area.paragraphs.size - 1)
        view.area.moveTo(shown, 0)
        view.area.showParagraphAtTop(shown)
    }

    override fun addContextMenuItems(items: (EditorMenuTarget) -> List<MenuItem>) =
        view.extensible.addContextMenuItems(items)

    override fun previewMenuItems(
        offset: Int,
        current: Boolean,
    ): List<MenuItem> = view.extensible.previewMenuItems(offset, current)

    override fun wipe() = view.wipe()

    override val fileDrop: FileDropTarget get() = view.extensible.fileDrop

    override val statusLine: Node get() = view.statusLine

    override val statusLineCaretShown: BooleanProperty get() = view.statusLine.caretShown
}
