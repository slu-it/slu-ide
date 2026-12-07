package dev.sluide.fileexplorer

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.fileexplorer.actions.CopyQuestion
import dev.sluide.fileexplorer.actions.DeleteQuestion
import dev.sluide.fileexplorer.actions.ExplorerCopies
import dev.sluide.fileexplorer.actions.ExplorerEdits
import dev.sluide.fileexplorer.actions.ExplorerMenuHost
import dev.sluide.fileexplorer.actions.ExplorerMoves
import dev.sluide.fileexplorer.actions.MoveQuestion
import dev.sluide.fileexplorer.actions.askForName
import dev.sluide.fileexplorer.actions.askForTextName
import dev.sluide.fileexplorer.actions.askToCopy
import dev.sluide.fileexplorer.actions.askToDelete
import dev.sluide.fileexplorer.actions.askToMove
import dev.sluide.fileexplorer.actions.buildExplorerMenu
import dev.sluide.fileexplorer.actions.comparePair
import dev.sluide.fileexplorer.generated.GeneratedFolderFilter
import dev.sluide.fileexplorer.search.buildSearchBar
import dev.sluide.fileexplorer.tree.EXPAND_DELAY
import dev.sluide.fileexplorer.tree.FileTreeItem
import dev.sluide.fileexplorer.tree.PathCell
import dev.sluide.fileexplorer.tree.TreeDragAndDrop
import dev.sluide.fileexplorer.tree.TreeOperations
import dev.sluide.fileexplorer.tree.TreeSearch
import dev.sluide.fileexplorer.tree.TreeWatches
import dev.sluide.fileexplorer.tree.defaultCopyModifier
import dev.sluide.fileexplorer.tree.hasFocus
import dev.sluide.fileexplorer.tree.isShown
import dev.sluide.fileexplorer.tree.keepSelection
import dev.sluide.fileexplorer.tree.selectRows
import dev.sluide.fileexplorer.tree.singleFolder
import dev.sluide.fileexplorer.tree.startWidth
import dev.sluide.fileexplorer.tree.walkedEntries
import dev.sluide.fileicons.FILE_ICONS_CSS
import dev.sluide.filewatcher.FileWatcher
import dev.sluide.librarycode.LibraryCode
import dev.sluide.librarycode.LibraryCodeSettings
import dev.sluide.settings.FontArea
import dev.sluide.settings.FontSettings
import dev.sluide.settings.FontSpec
import dev.sluide.texttypes.TextType
import dev.sluide.texttypes.TextTypeDetector
import javafx.application.Platform
import javafx.beans.InvalidationListener
import javafx.beans.Observable
import javafx.beans.WeakInvalidationListener
import javafx.beans.property.BooleanProperty
import javafx.beans.property.SimpleIntegerProperty
import javafx.beans.value.ChangeListener
import javafx.beans.value.ObservableValue
import javafx.beans.value.WeakChangeListener
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Alert
import javafx.scene.control.SelectionMode
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeView
import javafx.scene.input.ContextMenuEvent
import javafx.stage.Window
import javafx.util.Duration
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/**
 * Tree view showing the complete content of a folder, including hidden files. Every folder whose content has been
 * loaded is watched, so changes on disk show up by themselves; "Refresh" (context menu, F5) re-reads all of them.
 * Every entry has a [FileIcon], coloured by type in `file-icons.css` and sized to the explorer font, and is marked
 * as given by [markers]: a coloured name and bubbles after it.
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class FileExplorerView(
    private val fileWatcher: FileWatcher,
    fontSettings: FontSettings,
    /** The clipboard of Copy, Cut and Paste: the application's singleton, shared by the explorers of all windows. */
    private val clipboard: ExplorerClipboard,
    /** The explorer's settings: the application's singleton, shared by the explorers of all windows. */
    private val settings: ExplorerSettings,
    /** The library code settings (ADR 0150): library folders show a lock icon while it opens them read-only. */
    private val libraryCode: LibraryCodeSettings,
) : TreeView<Path>() {
    /** Called with a file the user wants to open (double-click or Enter). Never called for folders. */
    var onOpenFile: (Path) -> Unit = {}

    /**
     * Whether a file can be opened (e.g. by a file viewer), which decides between the text and binary icon for files
     * without a known extension. It may read the file; it is asked once per file and again after the file changed.
     */
    var canOpenFile: (Path) -> Boolean = { true }

    /**
     * How a file or folder (`directory`) is marked: the colour of its name and the bubbles after it. Asked whenever
     * an entry is shown; call [refreshMarkers] when the answers change.
     */
    var markers: (path: Path, directory: Boolean) -> FileMarkers = { _, _ -> FileMarkers.NONE }

    /** Called after files changed on disk in a loaded folder, and after a manual refresh. */
    var onFilesChanged: (Set<Path>) -> Unit = {}

    /**
     * Called after a file or folder was renamed or moved to another folder in the explorer, with its old and new path.
     * A folder's content moved along with it.
     */
    var onMoved: (from: Path, to: Path) -> Unit = { _, _ -> }

    /**
     * The files at or below a path that have unsaved changes; asked before the path is deleted, so the confirmation
     * can warn that they will be lost.
     */
    var unsavedUnder: (Path) -> List<Path> = { emptyList() }

    /**
     * Called after a file or folder was deleted in the explorer, a folder with everything in it, with the files with
     * unsaved changes the confirmation said would be lost ([unsavedUnder] when it asked). Not called if deleting failed,
     * even if it deleted a part of a folder.
     */
    var onDeleted: (path: Path, unsaved: List<Path>) -> Unit = { _, _ -> }

    /**
     * Shows the history of a file, e.g. in the git log area (ADR 0046); `null` leaves Show History out of the context
     * menu. Set by the window.
     */
    var showHistory: ((Path) -> Unit)? = null

    /**
     * Opens a terminal in a folder (ADR 0093); `null` leaves Open in Terminal out of the context menu. Set by the window.
     */
    var openInTerminal: ((Path) -> Unit)? = null

    /**
     * Finds in a folder: the context menu shows Find in Folder… for exactly one selected folder; `null` leaves it out.
     * Set by the window, whose Navigate menu owns Shortcut+Shift+F.
     */
    var findInFolder: ((Path) -> Unit)? = null

    /**
     * Compares two files, the upper one in the tree first (ADR 0113); `null` leaves Compare Files out of the context menu.
     * Set by the window.
     */
    var compareFiles: ((upper: Path, lower: Path) -> Unit)? = null

    /**
     * The names of the formats "Convert to" offers for a file (ADR 0115); `null`, or an empty list for the file, leaves
     * the submenu out of the context menu. Set by the window.
     */
    var conversionTargets: ((Path) -> List<String>)? = null

    /** Converts a file to the format of the given name, one of [conversionTargets]. Set by the window. */
    var convertFile: ((Path, String) -> Unit)? = null

    /** Actions on a folder, listed in the context menu after New Folder…. Set by the window. */
    var folderActions: List<FolderAction> = emptyList()

    /** Actions on a single file, listed in the context menu after Open for files they apply to. Set by the window. */
    var fileActions: List<FileAction> = emptyList()

    /** Whether Show History is enabled for a file (never for folders); asked when the context menu opens. */
    var canShowHistory: (Path) -> Boolean = { false }

    /** Asks whether to delete an entry; shows a confirmation dialog, tests replace it, since it blocks. */
    internal var confirmDelete: (DeleteQuestion) -> Boolean = { askToDelete(scene?.window, it) }

    /** Asks whether to move entries; shows a confirmation dialog, tests replace it, since it blocks. */
    internal var confirmMove: (MoveQuestion) -> Boolean = { askToMove(scene?.window, it) }

    /** Asks whether to copy entries; shows a confirmation dialog, tests replace it, since it blocks. */
    internal var confirmCopy: (CopyQuestion) -> Boolean = { askToCopy(scene?.window, it) }

    /**
     * Runs a delete or a copy, which may take long (e.g. `node_modules`), away from the JavaFX thread; tests replace it.
     */
    internal var runInBackground: (Runnable) -> Unit = { NamedThreads.virtual("sluide-file-operation", it) }

    /** Runs the end of a delete or a copy on the JavaFX thread; tests replace it. */
    internal var dispatch: (Runnable) -> Unit = Platform::runLater

    /**
     * Asks for a name, starting with `initial`, while `validate` tells what is wrong with it; `null` if cancelled.
     * Shows a dialog; tests replace it, since it blocks.
     */
    internal var askName: (title: String, initial: String, validate: (String) -> String?) -> String? =
        { title, initial, validate -> askForName(scene?.window, title, initial, validate) }

    /**
     * Asks for the name of a pasted image like [askName], showing `note(typed)` below the field; tests replace it,
     * since it blocks.
     */
    internal var askImageName: (initial: String, validate: (String) -> String?, note: (String) -> String?) -> String? =
        { initial, validate, note -> askForName(scene?.window, "Paste Image", initial, validate, note) }

    /** Asks for the final name of pasted text like [askImageName], `null` if cancelled; tests replace it. */
    internal var askTextName: (initialName: String, detected: TextType, folder: Path) -> String? =
        { initial, detected, folder -> askForTextName(scene?.window, initial, detected, folder) }

    /** Detects the type of pasted text (ADR 0188), read per paste; `ide` sets it, this default has built-in rules. */
    var textTypes: TextTypeDetector = TextTypeDetector()

    /** Shows an error message and waits until it is closed; tests replace it, since it blocks. */
    internal var showError: (String) -> Unit = { showAlert(scene?.window, Alert.AlertType.ERROR, it) }

    /** Shows a note and waits until it is closed; tests replace it, since it blocks. */
    internal var showInfo: (String) -> Unit = { showAlert(scene?.window, Alert.AlertType.INFORMATION, it) }

    /** Open in File Manager, Reveal and Open in Terminal; its seams are replaced by tests. */
    internal val fileManagerActions = buildFileManagerActions()

    // Loaded folders and the middle folders of compacted rows (ADR 0096).
    private val watches: TreeWatches =
        TreeWatches(fileWatcher, { isShown(it) }, { keepSelection(change = it) }) { changed ->
            onFilesChanged(changed)
            search.invalidate()
        }

    // Narrows the tree to the matches of the explorer search and restores it.
    private val search: TreeSearch = TreeSearch(this, ::topLevel) { watches.closeVanished() }

    // The hooks and test seams are read when an edit runs, not now, so later changes take effect.
    private val editHost = buildEditHost(watches, search) { parent, path -> operations.select(parent, path) }
    private val edits = ExplorerEdits(editHost)
    private val moves = ExplorerMoves(editHost, edits::canChange, edits::isBeingDeleted, edits::canChangePath)

    /**
     * Counts changes of the cut entries of [clipboard]; the cells listen to it. The clipboard is listened to weakly, so
     * it does not keep a closed window.
     */
    private val cutChanges = SimpleIntegerProperty()
    private val cutUpdater = InvalidationListener { cutChanges.set(cutChanges.get() + 1) }
    private val copies = ExplorerCopies(editHost, moves, { clipboard }, edits::canChange, edits::isBeingDeleted)

    // The clipboard has no change event: the cut is checked again when the explorer or its window gets the focus.
    private val windowFocused = sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::focusedProperty)

    /**
     * The entries the context menu was opened for, in row order; empty for the empty area, which stands for the
     * project folder.
     */
    private var menuTargets: List<FileTreeItem> = emptyList()

    /** Counts calls of [refreshMarkers]; the cells listen to it. */
    private val markerChanges = SimpleIntegerProperty()

    /** The top-level item of the opened (project) folder; `null` without one. */
    internal var projectItem: FileTreeItem? = null
        private set

    /** Whether middle folders are compacted (ADR 0096); shared by all windows, so the view listens to it weakly. */
    internal val compactFolders: BooleanProperty get() = settings.compactFolders
    private val compactUpdater = ChangeListener<Boolean> { _, _, _ -> operations.relist() }

    /** Whether generated folders are hidden (ADR 0158); shared by all windows, bound by the explorer bar's toggle. */
    internal val hideGeneratedFolders: BooleanProperty get() = settings.hideGeneratedFolders

    // The setting for shownEntries off the FX thread, updated before the change listeners run (invalidation first).
    @Volatile private var hidingGenerated = settings.hideGeneratedFolders.get()
    private val hidingMirror = InvalidationListener { hidingGenerated = settings.hideGeneratedFolders.get() }

    /** Which generated folders are hidden (ADR 0158); the revealed ones are forgotten when the setting changes. */
    private val generated = GeneratedFolderFilter { hidingGenerated }
    private val hideGeneratedUpdater =
        ChangeListener<Boolean> { _, _, _ ->
            generated.clearRevealed()
            operations.relist(ancestorFallback = true)
        }

    // Reveal, Collapse All, Refresh and listing again.
    private val operations = TreeOperations(this, ::topLevel, { projectItem }, generated, watches, search)

    /** How long typing in the search field waits before the search runs; tests shorten it. */
    internal var searchDelay: kotlin.time.Duration = 250.milliseconds

    private val searchControls = buildSearchBar { searchDelay }

    /** The search row to place above the tree (ADR 0176): the field and its status line. */
    val searchBar: Node get() = searchControls

    /** Takes the focus into the search field and selects its text. */
    internal fun focusSearch() = searchControls.focusAndSelectAll()

    /**
     * Whether git ignores a folder: true/false when the window's git status covers it, null when it does not (no
     * repository, no status yet, untrusted). Set on the FX thread; also called off it ([shownEntries]), so it must be safe
     * there (e.g. reading an immutable status snapshot).
     */
    var ignoredByGit: (Path) -> Boolean? by generated::ignoredByGit

    /** Whether git tracks a file: true when tracked, false when untracked or ignored, null when git has no say; as [ignoredByGit]. */
    var trackedByGit: (Path) -> Boolean? by generated::trackedByGit

    /**
     * Re-checks the generated folders and files of every loaded folder against [ignoredByGit] and [trackedByGit] after
     * the git status changed; re-lists only folders where one becomes shown or hidden. FX thread.
     */
    fun gitIgnoresChanged() = operations.gitIgnoresChanged()

    private val font = fontSettings.font(FontArea.EXPLORER)

    // Material Design icons leave a margin around the glyph, so they are a bit larger than the text.
    private val fileIconSize: ObservableValue<Int> = font.map { (it.size * ICON_SCALE).roundToInt() }

    /** How long a collapsed folder is held under a dragged entry before it expands; tests shorten it. */
    internal var dragExpandDelay: Duration = EXPAND_DELAY

    /** Whether the held Alt and Control keys make a drop copy; the platform's choice, tests set their own. */
    internal var dragCopyModifier: (isAltDown: Boolean, isControlDown: Boolean) -> Boolean = ::defaultCopyModifier

    /** Where an entry drag goes while the pointer is outside the tree (ADR 0206); `null` = nothing outside takes drags. */
    var dragOutside: ExplorerDragOutside? = null

    // Moving entries by drag and drop; the cells mark its drop target.
    private val dragAndDrop =
        TreeDragAndDrop(
            tree = this,
            projectItem = { projectItem },
            canChange = ::canChange,
            canDropInto = { !edits.isBeingDeleted(it.value) },
            selectedEntries = ::selectedEntries,
            reselect = { items -> selectRows(items.filter { isShown(it) }) },
            move = { items, folder -> move(items, folder) },
            copy = { items, folder -> copies.copyDrop(items, folder) },
            expandDelay = { dragExpandDelay },
            copyModifier = { alt, control -> dragCopyModifier(alt, control) },
            outside = { dragOutside },
        )

    init {
        // The top-level folders are the children of a hidden root, indented like a root shown by itself.
        isShowRoot = false
        setCellFactory {
            PathCell(
                fileIconSize,
                markerChanges,
                { path, directory -> markers(path, directory) },
                { path -> canOpenFile(path) },
                { target -> menuTargets = targetsFor(target) },
                { path -> requestOpen(path) },
                dragAndDrop.dropTarget,
                cutChanges,
                { path -> clipboard.isCut(path) },
                libraryCode.readOnly,
                { searchControls.search.query },
            )
        }
        clipboard.cutChanges.addListener(WeakInvalidationListener(cutUpdater))
        focusedProperty().addListener { _, _, focused -> if (focused) clipboard.checkCut() }
        windowFocused.addListener { _, _, focused -> if (focused == true) clipboard.checkCut() }
        compactFolders.addListener(WeakChangeListener(compactUpdater))
        settings.hideGeneratedFolders.addListener(WeakInvalidationListener(hidingMirror))
        settings.hideGeneratedFolders.addListener(WeakChangeListener(hideGeneratedUpdater))
        // The cells inherit the font.
        styleProperty().bind(font.map(FontSpec::toCss))
        stylesheets += checkNotNull(FileExplorerView::class.java.getResource("file-explorer.css")).toExternalForm()
        stylesheets += FILE_ICONS_CSS
        selectionModel.selectionMode = SelectionMode.MULTIPLE
        installExplorerKeys(
            this,
            ExplorerKeyHost(
                selectedEntries = ::selectedEntries,
                canChange = ::canChange,
                openFiles = ::openFiles,
                refreshAll = ::refreshAll,
                rename = ::rename,
                delete = ::delete,
                copy = copies::copy,
                cut = copies::cut,
                paste = copies::paste,
                cancelCut = copies::cancelCut,
                focusSearch = ::focusSearch,
                compare = { items ->
                    val hook = compareFiles
                    val pair = comparePair(items) { Files.isRegularFile(it.value) }
                    if (hook != null && pair != null) hook(pair.first.value, pair.second.value)
                    hook != null && pair != null
                },
            ),
        )
        contextMenu =
            buildExplorerMenu(
                ExplorerMenuHost(
                    targets = { menuTargets },
                    projectOpen = { projectItem != null },
                    canChange = ::canChange,
                    folderActions = { folderActions },
                    fileActions = { fileActions },
                    historyOffered = { showHistory != null },
                    canShowHistory = { canShowHistory(it) },
                    showHistory = { showHistory?.invoke(it) },
                    compareOffered = { compareFiles != null },
                    compareFiles = { upper, lower -> compareFiles?.invoke(upper, lower) },
                    conversionTargets = { conversionTargets },
                    convertFile = { file, format -> convertFile?.invoke(file, format) },
                    openFiles = { openFiles(it) },
                    create = { target, folder -> create(target, folder) },
                    runFolderAction = { action, target -> runFolderAction(action, target) },
                    rename = { rename(it) },
                    delete = { delete(it) },
                    pasteItem = { copies.pasteItem(it) },
                    cut = { copies.cut(it) },
                    copy = { copies.copy(it) },
                    paste = { copies.paste(it) },
                    fileManagerLabel = { fileManagerActions.label(it) },
                    openInFileManager = { fileManagerActions.open(it?.value) },
                    terminalOffered = { openInTerminal != null },
                    openInTerminal = { fileManagerActions.openTerminal(it?.value) },
                    findInFolderOffered = { findInFolder != null },
                    findInFolder = { findInFolder?.invoke(it) },
                    refreshAll = { refreshAll() },
                ),
            )
        // Cells for entries set the targets afterwards; a menu opened by keyboard is for the selection.
        addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED) { event ->
            menuTargets = if (event.isKeyboardTrigger) selectedEntries() else emptyList()
        }
    }

    /** The selected entries, in row order. */
    private fun selectedEntries(): List<FileTreeItem> =
        selectionModel.selectedItems.filterIsInstance<FileTreeItem>().sortedBy { getRow(it) }

    /** The targets of a menu opened on the row of [target]: the selection if it holds the row, else the row alone. */
    private fun targetsFor(target: FileTreeItem?): List<FileTreeItem> {
        val selected = selectedEntries()
        return if (target != null && selected.any { it === target }) selected else listOfNotNull(target)
    }

    /** Opens every regular file among [items], in the order given; returns how many it opened. */
    internal fun openFiles(items: List<FileTreeItem>): Int = items.count { requestOpen(it.value) }

    /**
     * Shows [root] (expanded) and after it each of [extraRoots] (collapsed) as top-level nodes; `open(null)` clears
     * the view.
     */
    fun open(
        root: Path?,
        extraRoots: List<ExplorerRoot> = emptyList(),
    ) {
        watches.closeAll()
        search.forget()
        val project = root?.let { topLevelItem(it, null, null) }
        project?.isExpanded = true
        projectItem = project
        val extras = extraRoots.map { topLevelItem(it.folder, it.label, it.folderIcons) }
        this.root =
            if (project == null && extras.isEmpty()) {
                null
            } else {
                TreeItem<Path>().apply {
                    isExpanded = true
                    children.setAll(listOfNotNull(project) + extras)
                }
            }
    }

    private fun topLevelItem(
        folder: Path,
        label: String?,
        folderIcons: FolderIcons?,
    ) = FileTreeItem(
        folder.toAbsolutePath().normalize(),
        label,
        folderIcons,
        compact = compactFolders::get,
        onChildrenAdded = watches::watchChildMiddles,
        onChildrenLoaded = watches::watch,
        libraryRoots = { LibraryCode.libraryRootKind(it) },
        generated = generated,
        searchFilter = { search.filter },
    )

    /** The top-level folders, the project first. */
    private fun topLevel(): List<FileTreeItem> = root?.children.orEmpty().filterIsInstance<FileTreeItem>()

    /**
     * Expands the top-level node holding [path] and the folders down to it, loading them, then selects and scrolls to
     * [path]; takes the focus only if [focus]. Returns false, expanding nothing, if no top-level node holds it or it
     * does not exist.
     */
    fun reveal(
        path: Path,
        focus: Boolean = false,
    ): Boolean = operations.reveal(path).also { if (it && focus) requestFocus() }

    /** Whether a top-level node holds [path], so that [reveal] may find it. */
    fun canReveal(path: Path): Boolean = operations.canReveal(path)

    /**
     * Collapses every folder of every top-level node; the project stays expanded, the others collapse. A selected row
     * that is hidden by it is replaced by its nearest ancestor still shown; the focus stays where it was. Revealed
     * generated folders hide again.
     */
    fun collapseAll() = operations.collapseAll()

    /**
     * Reads every loaded folder again, checks again whether its files can be opened and renews its watch, e.g. if a
     * change on disk was missed.
     */
    fun refreshAll() {
        operations.refreshAll()
        onFilesChanged(emptySet())
    }

    /**
     * Narrows the tree to [matches] and the folders holding them, or ends the search for `null`, expanding the folders
     * expanded before it and revealing the selection; see [TreeSearch.apply]. Never opens files or moves the focus.
     */
    internal fun applySearch(matches: List<Path>?) = search.apply(matches)

    /** Drops the entries the explorer added to the results while searching (revealed, created, moved), e.g. for a new query. */
    internal fun resetSearchExtras() = search.resetExtras()

    /** Whether a search filter is applied. */
    internal val searchActive: Boolean get() = search.filter != null

    /** The folders of the top-level rows, in tree order. FX thread. */
    fun searchRoots(): List<Path> = topLevel().map { it.value }

    /**
     * Fires (FX thread) after files changed in loaded folders, after [refreshAll], and after the Compact or Hide Generated
     * setting changed, so that the search can run again.
     */
    internal val searchInvalidated: Observable get() = search.invalidated

    /**
     * The width the explorer would like to start with: enough for the names of the shown entries with their icons and
     * indentation, in the explorer font, but at least 12 and at most 24 times its size (`tree.startWidth`),
     * so that a few short names still leave room and a long one does not take the window.
     */
    fun startWidth(): Double = startWidth(topLevel(), font.value)

    /**
     * What the tree lists in [folder] without the search filter ([walkedEntries]): sorted as the tree sorts, generated
     * entries hidden as it hides them (Hide Generated Files, revealed folders), `.git` dropped. Throws
     * [java.io.IOException], [java.io.UncheckedIOException] (mid-listing) or [SecurityException] for an unreadable
     * folder. Safe off the FX thread (ADR 0176): it reads the files, the setting's current value, the revealed entries
     * and git's answers ([ignoredByGit], [trackedByGit]), which must be safe to call there.
     */
    fun shownEntries(folder: Path): List<Path> = walkedEntries(folder, generated)

    /** The one selected folder (compacted row: its last folder) while the tree has the focus, else `null`. FX thread. */
    fun focusedFolder(): Path? = if (hasFocus(this)) singleFolder(selectedEntries()) else null

    /** Asks [markers] again for every shown entry. */
    fun refreshMarkers() {
        markerChanges.set(markerChanges.get() + 1)
    }

    /**
     * Asks for a name and creates a file or [folder] of that name in [target], which must be a folder; in the project
     * folder for `null`. The new entry is selected, and a new file opened.
     */
    internal fun create(
        target: FileTreeItem?,
        folder: Boolean,
    ) = edits.create(target, folder)

    /** Runs [action] on the folder for [target] (as for [create]); see [ExplorerEdits.runFolderAction]. */
    internal fun runFolderAction(
        action: FolderAction,
        target: FileTreeItem?,
    ) = edits.runFolderAction(action, target)

    private fun canChange(item: TreeItem<Path>?): Boolean = edits.canChange(item)

    /** Asks for a new name of [item] and renames it in its folder, reporting it to [onMoved]. */
    internal fun rename(item: FileTreeItem) = edits.rename(item)

    /** Asks once whether to delete [items] and deletes them permanently in the background, see [ExplorerEdits.delete]. */
    internal fun delete(items: List<FileTreeItem>) = edits.delete(items)

    /**
     * Asks once whether to move [items] into [folder] and moves them, reporting each to [onMoved]; see
     * [ExplorerMoves.move]. Dropping dragged entries on a folder runs it.
     */
    internal fun move(
        items: List<FileTreeItem>,
        folder: FileTreeItem,
    ) = moves.move(items, folder)

    /** The folder dragged entries would be moved into if released now; `null` while there is none. */
    internal fun dropTarget(): TreeItem<Path>? = dragAndDrop.dropTarget.value

    /** Passes [path] to [onOpenFile] if it is a regular file; returns whether it did. */
    internal fun requestOpen(path: Path): Boolean {
        if (!Files.isRegularFile(path)) return false
        onOpenFile(path)
        return true
    }
}

private const val ICON_SCALE = 1.25
