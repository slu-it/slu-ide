package dev.sluide.editors.core

import javafx.beans.value.ObservableBooleanValue
import javafx.beans.value.ObservableValue
import javafx.scene.Node
import javafx.scene.control.MenuItem
import java.io.IOException
import java.net.URI
import java.nio.file.Path

/**
 * Shows the content of a file, read-only or editable ([EditableFileView]). Every Spring bean implementing this
 * interface is asked by [FileViewers] whether it can show a file; [DefaultTextFileViewer] is always asked last.
 */
interface FileViewer {
    /** Whether this viewer can show [file]. Must be cheap and must not throw. */
    fun canOpen(file: Path): Boolean

    /** Creates the view for [file], which [canOpen] accepted. */
    @Throws(IOException::class)
    fun open(file: Path): FileView

    /**
     * Creates the view for [file], which [canOpen] accepted, for an open the user did not ask for, such as an agent's
     * over Thoreau MCP (ADR 0220): until the user acts in it, the view loads and fetches nothing remote. A preview shows
     * its source alone and renders nothing until the user switches to Split or Preview. By default [open], for viewers
     * whose views load nothing remote on their own; a viewer whose view reaches the network or runs a tool on open
     * without the project trust check cannot promise this and returns `null`, and the file is then shown as plain text
     * ([FileViewers.openSourceOnly]). Trust-gated runs on open (Gradle, Cargo, language servers) still start, a known
     * limit of ADR 0220.
     */
    @Throws(IOException::class)
    fun openSourceOnly(file: Path): FileView? = open(file)
}

/**
 * A viewer for exact file names or families of names (case-insensitive), preferred like a code viewer's name match over
 * viewers for the extension (ADR 0029, ADR 0057). [fileNames] and [fileNamePatterns] only rank the viewer; [canOpen]
 * must accept those files and should accept no others, or `FileViewers.viewerFor` ranks the extra files like an
 * extension match while picking by name (`viewerByName`) skips them.
 */
interface NamedFileViewer : FileViewer {
    val fileNames: Set<String>

    /**
     * Whole-name patterns (case-insensitive, the entire file name must match) that count like the exact [fileNames],
     * for families of names such as `docker-compose.<env>.yml`. Keep them narrow: unlike a code viewer's name
     * patterns they beat the viewers for the extension.
     */
    val fileNamePatterns: List<Regex> get() = emptyList()

    /**
     * Whole-name patterns (case-insensitive) that rank like a code viewer's name patterns: below the viewers for the
     * extension (and, for an [ExtensionFileViewer], below its own [ExtensionFileViewer.fileExtensions]), so that a broad
     * family such as `dockerfile\..+` leaves `Dockerfile.md` to the viewer for `.md` ([NameMatch]). Like the other
     * names they only rank the viewer; [canOpen] must accept those files.
     */
    val weakFileNamePatterns: List<Regex> get() = emptyList()
}

/**
 * A viewer for files at certain paths, e.g. in `.github/workflows`, preferred over every viewer matching by name or
 * extension (ADR 0074). It takes part only for files at those paths, whatever else it is (an [ExtensionFileViewer],
 * say). [matchesPath] only ranks the viewer; [canOpen] must still accept those files.
 */
interface PathFileViewer : FileViewer {
    /**
     * Whether [file] (absolute, or relative like a diff's name) is at one of this viewer's paths; looks at the
     * location only, never the disk, and not at the type of file: [canOpen] (or [ExtensionFileViewer.fileExtensions],
     * when by name) tells that. See [isInFolders].
     */
    fun matchesPath(file: Path): Boolean
}

/**
 * Whether the folders directly containing [file], the innermost last, end with [folders] exactly (case-sensitive):
 * `isInFolders(file, ".github", "workflows")` for `.github/workflows/ci.yml` and `/repo/.github/workflows/ci.yml`, not
 * for `workflows/ci.yml` or `.github/workflows/sub/ci.yml`. Looks at the path only; false for a bare file name.
 */
fun isInFolders(
    file: Path,
    vararg folders: String,
): Boolean {
    val parents = file.parent?.map { it.toString() } ?: return false
    return parents.size >= folders.size && parents.takeLast(folders.size) == folders.toList()
}

/**
 * A viewer for files with one of the [fileExtensions] (lower case, without the dot). [FileViewers] also picks it by
 * the name alone, without the file, e.g. for a commit's version of a file (ADR 0038). [fileExtensions] only tells
 * the name; [canOpen] must still accept those files.
 */
interface ExtensionFileViewer : FileViewer {
    val fileExtensions: Set<String>
}

/** A file shown by a [FileViewer]. */
interface FileView {
    /** The JavaFX node displaying the file. */
    val node: Node

    /**
     * Reads the file again and shows the new content, keeping scroll position and caret as far as possible.
     * Does nothing if the content did not change; on an [IOException] the old content stays. Never throws away
     * unsaved changes of an [EditableFileView]: with such changes, the view lets the user choose between them and the
     * new content.
     */
    @Throws(IOException::class)
    fun reload()

    /**
     * Releases what the view holds besides its node, e.g. stops the page of a `WebView` with its scripts, timers and
     * requests. Called once by whoever shows the view when it is no longer shown (its tab closed, or another view
     * took its place); the view is not used afterwards. Views that hold nothing do nothing.
     */
    fun dispose() {}

    /**
     * Clears what the view shows and remembers of its content (text, undo history, saved text, find state, rendered
     * output), as far as the JVM lets go of it, e.g. before a view of decrypted content is disposed. Callable on the FX
     * thread, more than once. Views that hold nothing worth wiping do nothing, as by default.
     */
    fun wipe() {}

    /** Items of the view for the context menu of its tab, after the file's own items; none by default. FX thread. */
    val tabMenuItems: List<MenuItem> get() = emptyList()

    /** The tooltip of the lock icon on the view's tab while [readOnlyMarked]; [LIBRARY_CODE_LOCK_TEXT] by default. */
    val lockMarkerText: String get() = LIBRARY_CODE_LOCK_TEXT

    /**
     * Gives the focus to the content at once, e.g. the text of a code view, or the source of a preview unless the
     * preview is shown alone; by default to the [node]. Used to give the focus back to the view, e.g. when a diff
     * shown over it is hidden; [focus] is what a view gets when its tab is shown.
     */
    fun focusText() = node.requestFocus()

    /**
     * Gives the focus to the view's main content, at once or as soon as that node is in a scene. Called whenever the
     * view's tab is shown (ADR 0050): the text of a code view, the source of a preview while it shows, the preview
     * while it is shown alone or zooms. Keeps caret and scroll position. By default [focusText], once the [node] is in
     * a scene; the default cannot drop a pending request on [dispose], so views with state that must not take the
     * focus afterwards (code views, previews, images) override it.
     */
    fun focus() = FocusWhenShown.of(node).request(node, ::focusText)

    /**
     * Follows the file to [to], where it was moved (e.g. renamed): from now on the view reads and saves it there, and
     * keeps everything else, including unsaved changes. Returns `false` if the view cannot follow it, as by default;
     * whoever shows the view then opens the file anew.
     */
    fun moved(to: Path): Boolean = false

    /**
     * Moves the caret to the start of [line] (0-based, kept within the text) and focuses the text, as Go to Line
     * does; the line becomes the first shown one unless it is fully in view. Shows the text first if the view hides
     * it. Does nothing in views without a caret, as by default.
     */
    fun showLine(line: Int) {}

    /**
     * Moves the caret to [column] (UTF-16 units) of [line] (both 0-based, kept within the text), focuses the text and
     * shows its line as [showLine] does for a line's start. By default [showLine], for views that only know lines.
     */
    fun showPosition(
        line: Int,
        column: Int,
    ) = showLine(line)

    /**
     * Shows [range] of the text without ever taking the focus, e.g. for a place an agent wants the user to see: an
     * empty range puts the caret at its start, any other is selected (anchor at its start, caret at its end; a range
     * given end first is turned round). Every value is kept within the text. The range's first line is scrolled to as
     * [showLine] does; if the view hides the text, it shows it first, as jumping to a line does. Does nothing in views
     * without a caret, as by default. FX thread.
     */
    fun revealRange(range: TextRange) {}

    /**
     * Lets the view open other files and web pages, e.g. when a link in it is clicked. Set by whoever shows the view;
     * views that never open anything ignore it.
     */
    var host: FileViewHost?
        get() = null
        set(_) {}

    /**
     * Why closing the view's tab from the UI should be confirmed first (e.g. "build.gradle.kts is still running
     * :app:test."), or `null`, as by default. Also asked, with the others, when the window closes.
     */
    val closeWarning: String? get() = null

    /**
     * What the view is doing, shown as a marker on its tab; [ViewActivity.NONE] by default. Changes on the FX thread.
     */
    val activity: ObservableValue<ViewActivity> get() = NO_ACTIVITY

    /** Whether the view shows its file read-only as library code (or similar), for a lock icon in its tab; FX thread. */
    val readOnlyMarked: ObservableBooleanValue get() = NOT_MARKED

    /**
     * Where files dragged from elsewhere in the IDE (the explorer) can be dropped into the view, e.g. the text of a code
     * view, or `null` if nowhere, as by default. FX thread.
     */
    val fileDrop: FileDropTarget? get() = null
}

/**
 * A stretch of a view's text as the editor shows it (unsaved changes included): lines and columns are 0-based, columns
 * count UTF-16 units. The end is exclusive.
 */
data class TextRange(
    val startLine: Int,
    val startColumn: Int,
    val endLine: Int,
    val endColumn: Int,
)

/**
 * A place in a view that takes dropped files ([FileView.fileDrop]); the points are screen coordinates. The drag
 * belongs to whoever started it, which calls [dragOver] while the pointer moves over the view, then [dragExit] or
 * [drop]. FX thread.
 */
interface FileDropTarget {
    /**
     * Shows the insertion caret at the text offset nearest the screen point; `false` (and no caret) when the point is
     * not over this target's text or the target takes no drops now (no handler, not editable).
     */
    fun dragOver(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ): Boolean

    /** Hides the insertion caret. */
    fun dragExit()

    /**
     * Hides the caret and hands [files] and the offset to the handlers in order until one takes them; `true` if one
     * did, which also focuses the editor.
     */
    fun drop(
        files: List<Path>,
        screenX: Double,
        screenY: Double,
    ): Boolean
}

/** The default [FileView.lockMarkerText]: what the lock icon on a tab of library code says. */
const val LIBRARY_CODE_LOCK_TEXT = "Library code, read-only"

/** What a view shows on its tab besides its name. */
enum class ViewActivity { NONE, RUNNING, FAILED }

/** The [FileView.activity] of views that never do anything worth a marker. */
private val NO_ACTIVITY: ObservableValue<ViewActivity> = ConstantValue(ViewActivity.NONE)

/** The [FileView.readOnlyMarked] of views that never show their file read-only. */
private val NOT_MARKED: ObservableBooleanValue = ConstantBoolean(false)

/** A [FileView] in which the file can be edited and saved. */
interface EditableFileView : FileView {
    /** Whether the view has changes that are not saved. */
    val dirty: ObservableBooleanValue

    /** Writes the edited text to the file, in place, with the file's line endings; then the view is not [dirty]. */
    @Throws(IOException::class)
    fun save()

    /**
     * Marks the lines that differ from the original of [diff] (e.g. the last commit) beside the text, for the file as
     * it is on disk; `null` removes the markers. Views without such markers ignore it.
     */
    fun showChanges(diff: TextDiff?) {}
}

/** A view whose text can be read and replaced, e.g. by a form beside it or another file's view (ADR 0057). */
interface TextEditableView : FileView {
    /** The text with unsaved changes, `\n` line breaks. */
    val text: String

    /** Whether [replaceText] can change the text; `false` e.g. while the view is read-only. */
    val canReplaceText: Boolean get() = true

    /**
     * Replaces the text with [text] (`\n` line breaks) as one undoable change, keeping the caret and scroll position
     * where possible; marks the view dirty if it differs from the saved text. Does nothing if equal. Returns whether
     * the text could be replaced: `true` also if it was equal, `false` if not [canReplaceText]. FX thread.
     */
    fun replaceText(text: String): Boolean
}

/** What a [FileView] can ask of the IDE showing it. */
interface FileViewHost {
    /** Shows [file] in the IDE, e.g. in a tab; `false` if it cannot be shown. */
    fun openFile(file: Path): Boolean

    /**
     * Shows [file] like [openFile(file)][openFile], with the caret at the start of its [line] (0-based) if its view has
     * one ([FileView.showLine]), e.g. when a box of a graph is clicked. By default only opens it.
     */
    fun openFile(
        file: Path,
        line: Int,
    ): Boolean = openFile(file)

    /**
     * Shows [file] like [openFile(file)][openFile], with the caret at [column] (UTF-16 units) of its [line] (both
     * 0-based) if its view has one ([FileView.showPosition]), e.g. to go to a declaration. By default
     * [openFile(file, line)][openFile].
     */
    fun openFile(
        file: Path,
        line: Int,
        column: Int,
    ): Boolean = openFile(file, line)

    /**
     * Shows [uri] outside the IDE, e.g. a web page in the system browser; a local file (`file:` URI) opens in the
     * system's default app for it (the PDF view's Open in Default App).
     */
    fun openWebPage(uri: URI)

    /** The folder of the project the view belongs to, if any; HTML previews may use its files (ADR 0018). */
    val projectFolder: Path? get() = null

    /**
     * Shows the changes of [file] against its original side by side, at the change at its [line] (0-based), e.g. when
     * a change marker is clicked. Does nothing if the IDE has no diff of the file.
     */
    fun showChanges(
        file: Path,
        line: Int,
    ) {}

    /**
     * The service registered under exactly [type] in the window showing the view (see [WindowServices]), e.g. the HTTP
     * client's session with its cookies and tokens; `null` if there is none (e.g. in tests). Viewers are shared by all
     * windows, so per-window state reaches their views this way (ADR 0026, ADR 0070).
     */
    fun <T : Any> windowService(type: Class<T>): T? = null

    /**
     * The text of [file] as its open tab shows it, unsaved changes included; `null` if it is not open in a
     * [TextEditableView] that [can replace its text][TextEditableView.canReplaceText] (read it from disk then).
     * FX thread.
     */
    fun currentText(file: Path): String? = null

    /**
     * Changes the text of [file] in its tab to `edit(text)` (`\n` line breaks), opening the file in a tab that is not
     * selected if it is not open; the change stays unsaved. `false` if the file cannot be shown in a
     * [TextEditableView] or its view cannot replace its text, e.g. it does not exist or is read-only; [edit] is not
     * called then. FX thread.
     */
    fun editText(
        file: Path,
        edit: (String) -> String,
    ): Boolean = false

    /**
     * Saves the editor text of the open [file] as File → Save does (errors shown by the host); `true` when the file on
     * disk holds the editor's text (saved now, or nothing was unsaved, or the view is not editable), `false` if the
     * file is not open or could not be saved, as by default. FX thread.
     */
    fun save(file: Path): Boolean = false
}
