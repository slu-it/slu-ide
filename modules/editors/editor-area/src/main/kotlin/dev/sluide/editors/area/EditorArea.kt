package dev.sluide.editors.area

import dev.sluide.editors.core.ConstantBoolean
import dev.sluide.editors.core.EditableFileView
import dev.sluide.editors.core.FileView
import dev.sluide.editors.core.FileViewHost
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.TextDiff
import dev.sluide.editors.core.TextRange
import dev.sluide.editors.core.WindowServices
import dev.sluide.filewatcher.FileWatcher
import dev.sluide.settings.FontArea
import dev.sluide.settings.FontSettings
import dev.sluide.settings.FontSpec
import javafx.beans.value.ObservableBooleanValue
import javafx.beans.value.ObservableValue
import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.scene.layout.BorderPane
import org.springframework.context.annotation.Scope
import org.springframework.stereotype.Component
import java.io.IOException
import java.net.URI
import java.nio.file.Path

private val log = System.getLogger(EditorArea::class.java.name)

/**
 * Central area showing open files, one tab per file, and other [EditorTab]s such as terminals. Open files are
 * watched: a tab reloads when its file changes on disk and closes when the file is deleted or can no longer be shown
 * (e.g. it became binary), unless it has unsaved changes. The lines changed against an original ([diffOf]) are marked
 * in the editor ([EditableFileView.showChanges]); [toggleDiff] shows them side by side over it. Edited files are saved
 * with [save] and [saveAll]; closing them asks to save first ([confirmSave]).
 */
@Component
// One instance per IDE window (the "window" scope of the ide module, ADR 0014).
@Scope("window")
class EditorArea(
    internal val fileViewers: FileViewers,
    internal val fileWatcher: FileWatcher,
    fontSettings: FontSettings,
) : BorderPane() {
    internal val editorTabs = EditorTabs()
    private val attention =
        TabAttention(
            editorTabs,
            sceneProperty().flatMap { it.windowProperty() }.flatMap { it.focusedProperty() }.orElse(false),
        )
    internal val tabStrip =
        TabStrip(editorTabs, Side.LEFT, attention.marked, ::confirmClosing, ::selectChosen, ::moveTab)
    private val rightStrip =
        TabStrip(editorTabs, Side.RIGHT, attention.marked, ::confirmClosing, ::selectChosen, ::moveTab)
    private val leftPane = SidePane(Side.LEFT, tabStrip, editorTabs, ::focusChosen)
    private val rightPane = SidePane(Side.RIGHT, rightStrip, editorTabs, ::focusChosen)

    /** The tab strip of [side]; the right one exists for the area's lifetime, but is shown only while it has tabs. */
    internal fun stripOf(side: Side): TabStrip = if (side == Side.LEFT) tabStrip else rightStrip

    /**
     * Asked before tabs are closed from the UI if some of them have a [EditorTab.closeWarning]; returns whether to
     * close them. Shows a confirmation dialog; tests replace it.
     */
    var confirmClose: (warnings: List<String>) -> Boolean = { warnings -> askToCloseTabs(scene?.window, warnings) }

    /**
     * Asked before files with unsaved changes are closed, with their paths in the [projectFolder] (full paths outside of
     * it): whether to save them first, close them without saving or close nothing. Shows a dialog ([askToSave]); tests
     * replace it.
     */
    var confirmSave: (files: List<String>) -> SaveChoice = { files -> askToSave(scene?.window, files) }

    /**
     * Asked before a git operation, named by its action ("Check Out", "Cherry-Pick"), changes files with unsaved changes
     * on disk ([saveBeforeGitChange]), with their paths as for [confirmSave]: whether to save them first, go on anyway
     * ([SaveChoice.DISCARD], which keeps the changes in their tabs) or not go on. Shows a dialog
     * ([askToSaveBeforeGitChange]); tests replace it.
     */
    var confirmSaveBeforeGitChange: (files: List<String>, action: String) -> SaveChoice =
        { files, action -> askToSaveBeforeGitChange(scene?.window, files, action) }

    /** Shows an error message, e.g. that a file could not be saved, and waits until it is closed; tests replace it. */
    var showError: (message: String) -> Unit = { showErrorAlert(scene?.window, it) }
    internal val watches = mutableMapOf<EditorTab, AutoCloseable>()

    /**
     * Gives the callback the diff of a file against its original (e.g. the last commit), `null` if it has none (ADR
     * 0021), on the JavaFX thread, maybe later (ADR 0062). Its changes are marked in the file's editor. Asked when a
     * file is opened, when it changes on disk and on [refreshDiffs]; only the answer to the newest request counts.
     */
    var diffOf: (Path, (TextDiff?) -> Unit) -> Unit = { _, done -> done(null) }

    /** Shows a web page outside the IDE when a file view asks for it, e.g. for a clicked link; set by the window. */
    var openWebPage: (URI) -> Unit = {}

    /** The project folder of the window, whose files HTML previews may use; set by the window. */
    var projectFolder: () -> Path? = { null }

    /** What the window offers in the tabs' context menus: Show History, Select in Explorer; set by the window. */
    val tabMenu: TabMenuHooks get() = tabStrip.menuHooks

    /** The file of the selected tab, `null` if it shows none (a terminal, a diff, no tab); follows a moved file. */
    val selectedFile: ObservableValue<Path?> =
        editorTabs.selected.flatMap { (it as? OpenFile)?.pathProperty }

    /**
     * Called on the FX thread with the path of each file tab removed from the tabs in any way (closed from the UI,
     * [closeAll], [closeUnder], after a delete, or a move its tab cannot follow) when no tab of that path is open in this
     * area anymore, e.g. not when a tab is replaced by a new view of the same file; a move followed in place reports
     * nothing. Called after the views are disposed; set by the window.
     */
    var onFileClosed: (Path) -> Unit = {}

    /**
     * Called on the FX thread with the path of each file saved from a tab ([save], [saveAll], saving before closing or
     * before a change of the working tree), once it is written; set by the window.
     */
    var onFileSaved: (Path) -> Unit = {}

    /** The services of the window that file views look up by exact type ([FileViewHost.windowService], ADR 0070). */
    val windowServices = WindowServices()

    /** Another file's tab for views that edit it; opened without being selected or focused (ADR 0057). */
    private val tabTexts =
        TabTexts(editorTabs) { path -> openTab(path, select = false) { view -> TabTexts.editable(view) != null } }

    /** Lets the file views open files in this area and web pages through [openWebPage]. */
    private val viewHost = ViewHost(this, this::showChangesAt, tabTexts)

    /** The editor font as CSS; file views and diffs inherit it from their tab's node. */
    private val editorCss = fontSettings.font(FontArea.EDITOR).map(FontSpec::toCss)

    /** The files whose tabs the last operation removed, reported by [onFileClosed] once their views are disposed. */
    private val closedPaths = mutableSetOf<Path>()

    init {
        editorTabs.afterDispose = {
            val closed = closedPaths.toList().also { closedPaths.clear() }
            closed.filter { editorTabs.find(it) == null }.forEach(onFileClosed)
        }
        // Every way of opening or closing a tab changes the list: file views and diffs get the editor font, closed
        // tabs lose their watch and font binding.
        editorTabs.tabs.addListener(
            ListChangeListener { change ->
                while (change.next()) {
                    change.removed.forEach { tab ->
                        watches.remove(tab)?.close()
                        // Unbinding also lets the shared font binding forget the closed view.
                        if (tab.usesEditorFont) tab.content.styleProperty().unbind()
                        if (tab is OpenFile) closedPaths.add(tab.path)
                    }
                    change.addedSubList.filter { it.usesEditorFont }.forEach {
                        it.content.styleProperty().bind(
                            editorCss,
                        )
                    }
                }
            },
        )
        styleClass += "editor-area"
        stylesheets += checkNotNull(EditorArea::class.java.getResource("editor.css")).toExternalForm()
        center =
            EditorSides(editorTabs, leftPane, rightPane, ::moveTab) { tab ->
                // The focus left with the right pane and has nowhere else to go, so tabs without focusOnShow get it too.
                if (tab is OpenFile) focus(tab) else tab.content.requestFocus()
            }
    }

    /** Whether a [dev.sluide.editors.core.FileViewer] can show [file], i.e. whether [open] would open it. */
    fun canOpen(file: Path): Boolean = fileViewers.viewerFor(file) != null

    /**
     * Shows [file] in a tab: selects its tab if it is already open, otherwise opens a new one with the first
     * [dev.sluide.editors.core.FileViewer] that can show it. Either way the file's view takes the focus
     * ([FileView.focus]). Returns `false` if no viewer can show or read it.
     */
    fun open(file: Path): Boolean {
        val path = file.toAbsolutePath().normalize()
        editorTabs.find(path)?.let {
            editorTabs.select(it)
            focus(it)
            return true
        }
        val openFile = openTab(path, select = true) ?: return false
        focus(openFile)
        return true
    }

    /** Opens [file] like [open], then puts the caret at the 0-based [line] and [column]; `false` if it cannot be shown. */
    fun open(
        file: Path,
        line: Int,
        column: Int,
    ): Boolean = viewHost.openFile(file, line, column)

    /**
     * Lets the tabs of files at or below [from] follow them to [to], where they were moved, e.g. a renamed file or
     * folder. Call it right after the move: the watch of a renamed file reports its old path as deleted, which would
     * close a clean tab, and the watches of the files in a renamed folder follow the folder without reporting
     * anything, which would leave their tabs at paths that no longer exist.
     *
     * A tab keeps its view if the view can follow its file ([FileView.moved]) and the same viewer shows the new path;
     * otherwise it shows the file in a new view in its place. A tab with unsaved changes always keeps its view and
     * changes, also if a new name would be shown by another viewer. If a tab is open at the new path already (one with
     * unsaved changes whose file was deleted), it stays the file's tab and shows the file now there: the moved tab
     * closes, or keeps its unsaved changes at the old path, where it shows its file deleted.
     */
    fun moved(
        from: Path,
        to: Path,
    ) {
        val source = from.toAbsolutePath().normalize()
        val target = to.toAbsolutePath().normalize()
        for (openFile in editorTabs.filesUnder(source)) {
            follow(openFile, target.resolve(source.relativize(openFile.path)))
        }
    }

    /** Asks [diffOf] again for every open file and marks its changes. Call it when the answers may have changed. */
    fun refreshDiffs() = editorTabs.files.forEach { showChanges(it) }

    /** Whether the selected tab is a file with a diff, or shows it: whether [toggleDiff] does something. */
    val canToggleDiff: ObservableValue<Boolean> =
        editorTabs.selected.flatMap { (it as? OpenFile)?.hasDiff ?: NO_DIFF }.orElse(false)

    /** Whether [closeSelected] does something. */
    val canCloseSelected: ObservableValue<Boolean> =
        editorTabs.selected.flatMap { it?.closableByShortcut }.orElse(false)

    /**
     * Shows the diff of the selected file ([diffOf]) side by side over its editor, or the editor again while the diff
     * is shown. The diff is of the file as saved; the editor keeps its unsaved changes, caret and undo history
     * meanwhile. Does nothing unless [canToggleDiff], e.g. for files without changes.
     */
    fun toggleDiff() {
        val openFile = editorTabs.selected.get() as? OpenFile ?: return
        if (openFile.diffView != null) hideDiff(openFile) else showDiff(openFile)
    }

    /**
     * Gives the focus to the selected tab: a file's view as when its tab is shown ([FileView.focus]), or its diff while
     * that is shown; the content of any other tab; the area itself without tabs.
     */
    fun focusSelected() {
        when (val tab = editorTabs.selected.get()) {
            null -> requestFocus()
            is OpenFile -> focus(tab)
            else -> tab.content.requestFocus()
        }
    }

    /**
     * Selects [tab], which the user chose (e.g. clicked its header), and focuses it if it shows a file or asks for the
     * focus ([EditorTab.focusOnShow]).
     */
    private fun selectChosen(tab: EditorTab) {
        editorTabs.select(tab)
        focusChosen(tab)
    }

    /** Moves [tab] to [side] at [index] (the context menu, a drop) and focuses it like a chosen tab. */
    private fun moveTab(
        tab: EditorTab,
        side: Side,
        index: Int,
    ) {
        editorTabs.moveTo(tab, side, index)
        focusChosen(tab)
    }

    /** Focuses [tab] as when it is chosen: a file's view, other tabs only with [EditorTab.focusOnShow]. */
    private fun focusChosen(tab: EditorTab) {
        if (tab is OpenFile) focus(tab) else focusIfOnShow(tab)
    }

    /** Focuses the content of a tab that is no file and asks for it ([EditorTab.focusOnShow]). */
    private fun focusIfOnShow(tab: EditorTab) {
        if (tab.focusOnShow) tab.content.requestFocus()
    }

    private fun focus(openFile: OpenFile) {
        openFile.diffView?.node?.requestFocus() ?: openFile.editor.focus()
    }

    /**
     * Adds [tab] after the open tabs and selects it. Its [EditorTab.dispose] is called when it is closed. A tab with
     * [EditorTab.focusOnShow] gets the focus.
     */
    fun open(tab: EditorTab) {
        editorTabs.open(tab)
        // The selection may have focused it already (when the area had the focus); asking again changes nothing.
        focusIfOnShow(tab)
    }

    /**
     * Opens [tab] at the end of the right side if [right], else of the left one, and selects it there; when it is open
     * already, selects it where it is. Neither moves the focus nor changes the side the keyboard acts on: for a tab the
     * app shows beside the user's work (the Tests tab). The right side opens if it was closed, as when a tab is dropped
     * on the right half; without tabs on the left, the tab opens there, on the only side.
     */
    fun openOnSide(
        tab: EditorTab,
        right: Boolean,
    ) {
        if (tab in editorTabs.tabs) {
            editorTabs.show(tab)
        } else {
            editorTabs.openOn(tab, if (right) Side.RIGHT else Side.LEFT)
        }
    }

    /**
     * Shows [file] beside the user's work, e.g. for a place an agent wants the user to see, and then, if [range] is
     * given, lets its view reveal it ([FileView.revealRange]). Never moves the focus or changes the side the keyboard
     * acts on, and, unlike a jump of the user's, is no place for Back and Forward (ADR 0146). Returns `false` if no
     * viewer can show or read the file. FX thread.
     *
     * A file that is not open opens like [open] does, on the right side if [right], else on the left one (with
     * [openOnSide]'s rules); one that is open already is selected where it is. What a side shows never changes while
     * the focus is in that side, which would cover what the user works in: a new file then opens on the other side, and
     * an open one that the side does not show moves to the other side and is shown there. One it shows stays as it is.
     *
     * With [sourceOnly], for an open the user did not ask for (an agent's, ADR 0220), a file that is not open gets the
     * view its viewer opens for that ([FileViewers.openSourceOnly]): one that loads nothing remote until the user acts
     * in it, a preview in Source rendering nothing, else plain text. Its tab stays so when its file is renamed. A file
     * that is open already keeps its view and mode, which are the user's.
     */
    fun openFileOnSide(
        file: Path,
        right: Boolean,
        range: TextRange?,
        sourceOnly: Boolean = false,
    ): Boolean {
        val path = file.toAbsolutePath().normalize()
        val focused = focusedSide()
        val existing = editorTabs.find(path)
        val openFile =
            if (existing != null) {
                existing.also { showBeside(it, focused) }
            } else {
                val requested = if (right) Side.RIGHT else Side.LEFT
                val side = if (requested == focused) requested.other else requested
                openTab(path, select = false, right = side == Side.RIGHT, sourceOnly) ?: return false
            }
        range?.let(openFile.editor::revealRange)
        return true
    }

    /** The side the focus is in, `null` if it is in neither (the explorer, a terminal outside the area, nowhere). */
    private fun focusedSide(): Side? {
        val owner = scene?.focusOwner ?: return null
        return listOf(leftPane, rightPane).firstOrNull { owner.isInside(it) }?.side
    }

    /** Shows the open [tab] without changing what the [focused] side shows. */
    private fun showBeside(
        tab: EditorTab,
        focused: Side?,
    ) {
        val side = editorTabs.sideOf(tab)
        if (side != focused) {
            editorTabs.show(tab)
        } else if (editorTabs.selectedOf(side).get() !== tab) {
            editorTabs.moveTo(tab, side.other, makeCurrent = false)
        }
    }

    /** Whether the tab of [file] is on the right side; `null` when [file] has no tab. */
    fun isOnRight(file: Path): Boolean? =
        editorTabs.find(file.toAbsolutePath().normalize())?.let { editorTabs.sideOf(it) == Side.RIGHT }

    /**
     * Whether the open [tab] is on the right side; `null` when it is not open. With [openOnSide] it lets a window
     * replace a tab by a new one on the same side.
     */
    fun isOnRight(tab: EditorTab): Boolean? = if (tab in editorTabs.tabs) editorTabs.sideOf(tab) == Side.RIGHT else null

    /** Selects [tab], one of the open [tabs]; a tab with [EditorTab.focusOnShow] gets the focus. */
    fun select(tab: EditorTab) {
        editorTabs.select(tab)
        focusIfOnShow(tab)
    }

    internal fun warn(
        what: String,
        path: Path,
        e: IOException,
    ) = log.log(System.Logger.Level.WARNING, "$what $path", e)

    internal fun hosted(view: FileView): FileView = view.apply { host = viewHost }

    /** Closes the selected tab if it is closable by shortcut, asking as the tab strip does. FX thread. */
    fun closeSelected() {
        val tab = editorTabs.selected.get()?.takeIf { it.closableByShortcut.value } ?: return
        if (confirmClosing(listOf(tab))) editorTabs.close(tab)
    }

    /**
     * Asks to save the files with unsaved changes before all tabs close with the window ([confirmSave]); call it
     * before [closeAll]. Returns whether to go on closing: `false` if the user cancelled or saving failed.
     */
    fun confirmCloseAll(): Boolean = saveBeforeClosing(editorTabs.tabs)

    /**
     * Asks to save the files at or below [folder] (a repository) with unsaved changes before a git operation, named by
     * its [action] ("Check Out", "Cherry-Pick", "Reset"), changes files there ([confirmSaveBeforeGitChange]): Save saves
     * them, "<action> Anyway" keeps the changes in their tabs, which then offer to reload the changed file or keep them,
     * Cancel does nothing. Returns whether to go on: `false` if the user cancelled or saving failed.
     */
    fun saveBeforeGitChange(
        folder: Path,
        action: String,
    ): Boolean {
        val dirty = editorTabs.filesUnder(folder).filter { it.isDirty }
        if (dirty.isEmpty()) return true
        return when (confirmSaveBeforeGitChange(dirty.map { shownPath(it.path, projectFolder()) }, action)) {
            SaveChoice.SAVE -> dirty.map(::save).all { it }
            SaveChoice.DISCARD -> true
            SaveChoice.CANCEL -> false
        }
    }

    /**
     * Saves the file of the selected tab if it has unsaved changes. Returns `false` if saving failed, after showing
     * why; the tab keeps its unsaved changes then.
     */
    fun save(): Boolean = (editorTabs.selected.get() as? OpenFile)?.let(::save) ?: true

    /** Saves every open file with unsaved changes, like [save]; `false` if one of them could not be saved. */
    fun saveAll(): Boolean = editorTabs.files.map(::save).all { it }

    /**
     * Saves the tab of [file] like [save], also when it is not selected; `true` when saved or nothing was unsaved,
     * `false` if [file] has no tab or saving failed (after showing why).
     */
    fun save(file: Path): Boolean = editorTabs.find(file.toAbsolutePath().normalize())?.let(::save) ?: false

    /** The view of [file]'s tab, the one it was opened with ([OpenFile.editor]), or `null` if it has no tab. */
    fun viewOf(file: Path): FileView? = editorTabs.find(file.toAbsolutePath().normalize())?.editor

    /** Closes [tab] without asking, e.g. a command tab that has ended; does nothing if it is not open. */
    fun close(tab: EditorTab) = editorTabs.close(tab)

    /** Closes all tabs without asking, including the ones that do not show files. */
    fun closeAll() = editorTabs.closeAll()

    /** The open files at or below [path] with unsaved changes, e.g. to warn before [path] is deleted. */
    fun dirtyUnder(path: Path): List<Path> = editorTabs.filesUnder(path).filter { it.isDirty }.map { it.path }

    /**
     * Closes the tabs of the files at or below [path] without asking, after [path] was deleted: those without unsaved
     * changes and those whose changes were [discarded] (e.g. counted as lost when the delete was confirmed). The other
     * tabs, edited since, keep their changes and show their file deleted; saving recreates it.
     */
    fun closeUnder(
        path: Path,
        discarded: List<Path>,
    ) {
        for (openFile in editorTabs.filesUnder(path)) {
            if (!openFile.isDirty || openFile.path in discarded) {
                editorTabs.close(openFile)
            } else {
                onChangedOnDisk(openFile)
            }
        }
    }

    /** The paths of all open files in tab order. */
    val openPaths: List<Path> get() = editorTabs.files.map { it.path }

    /**
     * All open tabs in tab order, observable and unmodifiable. A move, also to the other side, is a permutation of the
     * list, not a removal and an addition.
     */
    val tabs: ObservableList<EditorTab> get() = editorTabs.tabs

    /** Number of open files currently watched, for tests. */
    internal val watchCount: Int get() = watches.size

    /** The path of the file whose tab is selected, if a file tab is selected. */
    val selectedPath: Path? get() = (editorTabs.selected.get() as? OpenFile)?.path

    /** The selected tab, if any. */
    val selectedTab: EditorTab? get() = editorTabs.selected.get()

    /**
     * Marks the header of [tab] with a dot until the user looks at the tab: until it is shown (selected on its side)
     * while the window has the focus, or closed ([TabAttention]). Nothing when the user is looking at it now, or when
     * it is not open. FX thread.
     */
    fun markForAttention(tab: EditorTab) = attention.mark(tab)
}

/** The [OpenFile.hasDiff] of tabs that do not show files. */
private val NO_DIFF: ObservableBooleanValue = ConstantBoolean(false)
