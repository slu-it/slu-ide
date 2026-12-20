package dev.sluide.fileexplorer

import dev.sluide.fileexplorer.actions.ExplorerCopies
import dev.sluide.fileexplorer.actions.ExplorerEditHost
import dev.sluide.fileexplorer.actions.ExplorerMenuHost
import dev.sluide.fileexplorer.actions.FileManagerActions
import dev.sluide.fileexplorer.actions.comparePair
import dev.sluide.fileexplorer.tree.FileTreeItem
import dev.sluide.fileexplorer.tree.TreeSearch
import dev.sluide.fileexplorer.tree.TreeWatches
import dev.sluide.fileexplorer.tree.isShown
import dev.sluide.fileexplorer.tree.selectRow
import dev.sluide.fileexplorer.tree.selectRows
import javafx.scene.control.TreeItem
import java.nio.file.Files
import java.nio.file.Path

/*
 * How the explorer's action classes reach the view: their hosts, built of the view's hooks and test seams, each read
 * when an action runs, not when the host is built, so hooks set later and seams replaced by tests take effect.
 */

/** The host of the explorer's edits, moves and copies; [select] shows, selects and returns an entry below a folder. */
internal fun FileExplorerView.buildEditHost(
    watches: TreeWatches,
    search: TreeSearch,
    select: (parent: FileTreeItem, path: Path) -> TreeItem<Path>?,
) = ExplorerEditHost(
    projectItem = { projectItem },
    askName = { title, initial, validate -> askName(title, initial, validate) },
    askImageName = { initial, validate, note -> askImageName(initial, validate, note) },
    askTextName = { initial, detected, folder -> askTextName(initial, detected, folder) },
    textTypes = { textTypes },
    showError = { showError(it) },
    showInfo = { showInfo(it) },
    confirmDelete = { confirmDelete(it) },
    confirmMove = { confirmMove(it) },
    confirmCopy = { confirmCopy(it) },
    runInBackground = { runInBackground(it) },
    dispatch = { dispatch(it) },
    onMoved = { from, to -> onMoved(from, to) },
    unsavedUnder = { unsavedUnder(it) },
    onDeleted = { path, unsaved -> onDeleted(path, unsaved) },
    requestOpen = { requestOpen(it) },
    select = select,
    selectRow = { selectRow(it) },
    selectRows = { selectRows(it) },
    selectedItems = { selectionModel.selectedItems.filterNotNull() },
    rows = { (0 until expandedItemCount).mapNotNull { getTreeItem(it) } },
    isShown = { isShown(it) },
    closeWatchesUnder = { watches.closeUnder(it) },
    closeWatchesOfVanishedFolders = { watches.closeVanished() },
    keepFound = { search.keep(it) },
)

/** Open in File Manager, Reveal and Open in Terminal for the explorer. */
internal fun FileExplorerView.buildFileManagerActions() =
    FileManagerActions(
        projectFolder = { projectItem?.value },
        showError = { showError(it) },
        runInBackground = { runInBackground(it) },
        dispatch = { dispatch(it) },
        openInTerminal = { openInTerminal },
    )

/** The host of the explorer's keys: the actions of its selection, [copies] for the clipboard keys. */
internal fun FileExplorerView.buildKeyHost(
    copies: ExplorerCopies,
    selectedEntries: () -> List<FileTreeItem>,
    canChange: (TreeItem<Path>?) -> Boolean,
) = ExplorerKeyHost(
    selectedEntries = selectedEntries,
    canChange = canChange,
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
)

/** The host of the explorer's context menu; [targets] are the entries it was opened for. */
internal fun FileExplorerView.buildMenuHost(
    copies: ExplorerCopies,
    targets: () -> List<FileTreeItem>,
    canChange: (TreeItem<Path>?) -> Boolean,
) = ExplorerMenuHost(
    targets = targets,
    projectOpen = { projectItem != null },
    projectFolder = { projectItem?.value },
    canChange = canChange,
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
)
