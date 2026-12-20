package dev.sluide.fileexplorer.actions

import dev.sluide.fileexplorer.COMPARE_KEYS
import dev.sluide.fileexplorer.COPY_KEYS
import dev.sluide.fileexplorer.CUT_KEYS
import dev.sluide.fileexplorer.FIND_IN_FOLDER_KEYS
import dev.sluide.fileexplorer.FileAction
import dev.sluide.fileexplorer.FolderAction
import dev.sluide.fileexplorer.PASTE_KEYS
import dev.sluide.fileexplorer.tree.FileTreeItem
import javafx.scene.control.ContextMenu
import javafx.scene.control.Menu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.input.KeyCombination
import javafx.scene.input.KeyEvent
import java.nio.file.Files
import java.nio.file.Path

/** What the menu needs to know about one target: a folder, a regular file, and whether it can be renamed or deleted. */
internal data class MenuTarget(
    val isDirectory: Boolean,
    val isRegularFile: Boolean,
    val canChange: Boolean,
)

/** Which items of the context menu are enabled; see [menuState]. */
internal data class MenuState(
    val open: Boolean,
    val create: Boolean,
    val rename: Boolean,
    val delete: Boolean,
    val history: Boolean,
    val fileManager: Boolean,
    /** Exactly one regular file: the file manager item reveals it instead of opening a folder. */
    val reveal: Boolean,
    /** Open in Terminal: exactly one entry (a folder, or a regular file for its folder), or the empty area with a project. */
    val terminal: Boolean,
    /** Find in Folder: exactly one folder (a root or compacted row included). */
    val findInFolder: Boolean,
    val cut: Boolean,
    val copy: Boolean,
    val paste: Boolean,
    /** Compare Files: exactly two regular files. */
    val compare: Boolean,
)

/**
 * Enablement of the context menu for [targets] (none: the empty area, standing for the project folder if
 * [projectOpen]). [canShowHistory] is only asked for a single file. Paste is enabled if it would paste something
 * ([canPaste], decided as the paste itself decides: `ExplorerCopies.pasteItem`).
 */
internal fun menuState(
    targets: List<MenuTarget>,
    projectOpen: Boolean,
    canPaste: Boolean = false,
    canShowHistory: () -> Boolean,
): MenuState {
    val single = targets.singleOrNull()
    val create = if (targets.isEmpty()) projectOpen else single?.isDirectory == true
    return MenuState(
        open = targets.any { it.isRegularFile },
        create = create,
        rename = single?.canChange == true,
        delete = targets.isNotEmpty() && targets.all { it.canChange },
        history = single != null && !single.isDirectory && canShowHistory(),
        fileManager = create,
        reveal = single?.isRegularFile == true,
        terminal = if (targets.isEmpty()) projectOpen else single?.let { it.isDirectory || it.isRegularFile } == true,
        findInFolder = single?.isDirectory == true,
        cut = targets.isNotEmpty() && targets.all { it.canChange },
        copy = targets.isNotEmpty(),
        paste = canPaste,
        compare = comparePair(targets) { it.isRegularFile } != null,
    )
}

/** The two [items] to compare, in order: exactly two entries that are all regular files ([isRegularFile]), else `null`. */
internal fun <T> comparePair(
    items: List<T>,
    isRegularFile: (T) -> Boolean,
): Pair<T, T>? = if (items.size == 2 && items.all(isRegularFile)) items[0] to items[1] else null

/**
 * Shows [keys] in a menu item without being an accelerator: it matches no key. A control's context menu puts the
 * accelerators of its items into the whole scene (JavaFX's `ControlAcceleratorSupport`), where Shortcut+C would copy
 * explorer entries while the editor or terminal has the focus. The explorer's own key handler takes the keys instead.
 */
internal class ShownKeys(
    val keys: KeyCombination,
) : KeyCombination() {
    override fun match(event: KeyEvent): Boolean = false

    override fun getDisplayText(): String = keys.displayText

    override fun getName(): String = keys.name

    // By identity: KeyCombination compares only the modifiers, which would make it equal to unrelated combinations.
    override fun equals(other: Any?): Boolean = this === other

    override fun hashCode(): Int = System.identityHashCode(this)
}

/**
 * The [actions] the menu lists for [targets]: those that apply to the target if it is exactly one regular file
 * ([isRegularFile]), else none.
 */
internal fun fileActionsFor(
    targets: List<Path>,
    isRegularFile: (Path) -> Boolean,
    actions: List<FileAction>,
): List<FileAction> {
    val file = targets.singleOrNull()?.takeIf(isRegularFile) ?: return emptyList()
    return actions.filter { it.appliesTo(file) }
}

/** A target of the menu for folder actions: its path, and whether its row is a folder (as the row was built). */
internal data class FolderTarget(
    val path: Path,
    val isDirectory: Boolean,
)

/** A folder action the menu lists, and whether its item is enabled. */
internal data class FolderActionItem(
    val action: FolderAction,
    val enabled: Boolean,
)

/**
 * The [actions] the menu lists for [targets] (none: the empty area, standing for [projectFolder]). The folder is the
 * single target if its row is a folder, else none (as `ExplorerEdits.targetFolder` decides). An action without
 * `appliesTo` is listed always, enabled with a folder; one with it only if it says yes to the folder, and then enabled.
 */
internal fun folderActionsFor(
    targets: List<FolderTarget>,
    projectFolder: Path?,
    actions: List<FolderAction>,
): List<FolderActionItem> {
    val folder = if (targets.isEmpty()) projectFolder else targets.singleOrNull()?.takeIf { it.isDirectory }?.path
    return actions.mapNotNull { action ->
        val appliesTo = action.appliesTo
        when {
            appliesTo == null -> FolderActionItem(action, enabled = folder != null)
            folder != null && appliesTo(folder) -> FolderActionItem(action, enabled = true)
            else -> null
        }
    }
}

/**
 * The format names the "Convert to" submenu lists for [targets]: what [offer] says for the target if it is exactly one
 * regular file ([isRegularFile]); none without [offer] or for anything else.
 */
internal fun conversionTargetsFor(
    targets: List<Path>,
    isRegularFile: (Path) -> Boolean,
    offer: ((Path) -> List<String>)?,
): List<String> {
    val file = targets.singleOrNull()?.takeIf(isRegularFile) ?: return emptyList()
    return offer?.invoke(file).orEmpty()
}

/** What [buildExplorerMenu] needs from the explorer; read when the menu opens or an item runs. */
internal class ExplorerMenuHost(
    /** The entries the menu was opened for, in row order; empty for the empty area. */
    val targets: () -> List<FileTreeItem>,
    val projectOpen: () -> Boolean,
    /** The project folder the empty area stands for; null without a project. */
    val projectFolder: () -> Path?,
    val canChange: (FileTreeItem) -> Boolean,
    val folderActions: () -> List<FolderAction>,
    val fileActions: () -> List<FileAction>,
    /** Whether Show History is offered at all. */
    val historyOffered: () -> Boolean,
    val canShowHistory: (Path) -> Boolean,
    val showHistory: (Path) -> Unit,
    /** Whether Compare Files is offered at all. */
    val compareOffered: () -> Boolean,
    /** Compares two files, the upper one in the tree first. */
    val compareFiles: (upper: Path, lower: Path) -> Unit,
    /** The format names "Convert to" offers for a file; null (no hook) or empty hides the submenu. */
    val conversionTargets: () -> ((Path) -> List<String>)?,
    /** Converts a file to the format of this name. */
    val convertFile: (Path, String) -> Unit,
    val openFiles: (List<FileTreeItem>) -> Unit,
    val create: (target: FileTreeItem?, folder: Boolean) -> Unit,
    val runFolderAction: (FolderAction, FileTreeItem?) -> Unit,
    val rename: (FileTreeItem) -> Unit,
    val delete: (List<FileTreeItem>) -> Unit,
    /** The paste item for the targets (enabled, text), asked once when the menu opens. */
    val pasteItem: (List<FileTreeItem>) -> PasteItem,
    val cut: (List<FileTreeItem>) -> Unit,
    val copy: (List<FileTreeItem>) -> Unit,
    /** Pastes into the folder for the targets. */
    val paste: (List<FileTreeItem>) -> Unit,
    /** The label of the item opening a folder, or revealing a file, in the file manager of the system. */
    val fileManagerLabel: (reveal: Boolean) -> String,
    /** Opens the folder of the target, or reveals a file; null is the empty area. */
    val openInFileManager: (FileTreeItem?) -> Unit,
    /** Whether Open in Terminal is offered at all. */
    val terminalOffered: () -> Boolean,
    /** Opens a terminal in the folder (for a file, its folder; for the empty area, the project folder). */
    val openInTerminal: (FileTreeItem?) -> Unit,
    /** Whether Find in Folder is offered at all. */
    val findInFolderOffered: () -> Boolean,
    /** Finds in the folder of the row (for a compacted row, its last folder). */
    val findInFolder: (Path) -> Unit,
    val refreshAll: () -> Unit,
)

/**
 * The context menu of the explorer; its items are enabled when it opens, as [menuState] says, and the file actions
 * that apply ([fileActionsFor]) are listed after Open.
 */
internal fun buildExplorerMenu(host: ExplorerMenuHost): ContextMenu {
    val open = MenuItem("Open").apply { setOnAction { host.openFiles(host.targets()) } }
    val compare =
        shortcutItem("Compare Files", COMPARE_KEYS) {
            val targets = host.targets()
            if (targets.size == 2) host.compareFiles(targets[0].value, targets[1].value)
        }
    val convert = Menu("Convert to")
    val newFile = MenuItem("New File…").apply { setOnAction { host.create(host.targets().singleOrNull(), false) } }
    val newFolder = MenuItem("New Folder…").apply { setOnAction { host.create(host.targets().singleOrNull(), true) } }
    val rename = MenuItem("Rename…").apply { setOnAction { host.targets().singleOrNull()?.let(host.rename) } }
    val delete = MenuItem("Delete…").apply { setOnAction { host.delete(host.targets()) } }
    val cut = shortcutItem("Cut", CUT_KEYS) { host.cut(host.targets()) }
    val copy = shortcutItem("Copy", COPY_KEYS) { host.copy(host.targets()) }
    val paste = shortcutItem("Paste", PASTE_KEYS) { host.paste(host.targets()) }
    val history =
        MenuItem("Show History").apply {
            setOnAction {
                host
                    .targets()
                    .singleOrNull()
                    ?.value
                    ?.let(host.showHistory)
            }
        }
    val fileManager =
        MenuItem().apply { setOnAction { host.openInFileManager(host.targets().singleOrNull()) } }
    val terminal =
        MenuItem(
            "Open in Terminal",
        ).apply { setOnAction { host.openInTerminal(host.targets().singleOrNull()) } }
    val findInFolder =
        shortcutItem("Find in Folder…", FIND_IN_FOLDER_KEYS) {
            host
                .targets()
                .singleOrNull()
                ?.takeIf { it.isDirectory }
                ?.let { host.findInFolder(it.value) }
        }
    val historySeparator = SeparatorMenuItem()
    val actionItems = mutableListOf<MenuItem>()
    val fileActionItems = mutableListOf<MenuItem>()
    return ContextMenu(
        open,
        compare,
        convert,
        SeparatorMenuItem(),
        cut,
        copy,
        paste,
        SeparatorMenuItem(),
        newFile,
        newFolder,
        SeparatorMenuItem(),
        rename,
        delete,
        historySeparator,
        history,
        SeparatorMenuItem(),
        fileManager,
        terminal,
        findInFolder,
        SeparatorMenuItem(),
        MenuItem("Refresh").apply { setOnAction { host.refreshAll() } },
    ).apply {
        setOnShowing {
            val targets = host.targets()
            val pasteItem = host.pasteItem(targets)
            val state =
                menuState(
                    targets.map { MenuTarget(it.isDirectory, Files.isRegularFile(it.value), host.canChange(it)) },
                    host.projectOpen(),
                    pasteItem.enabled,
                ) { host.canShowHistory(targets.single().value) }
            items.removeAll(fileActionItems)
            fileActionItems.clear()
            val paths = targets.map { it.value }
            fileActionsFor(paths, Files::isRegularFile, host.fileActions()).mapTo(fileActionItems) { action ->
                // The icon takes the colour of the item's text, in both themes and on the focused item. Inline: a
                // Control's context menu is shown relative to the window, without owner node, so its styleable parent
                // is the scene root and the view's stylesheets never reach it; Modena's text colour over -fx-background
                // follows the focused item's highlight. Appended: an ikonli FontIcon keeps its glyph font inline.
                val icon = action.icon?.invoke()?.apply { style = "$style $FILE_ACTION_ICON_STYLE".trim() }
                MenuItem(action.label, icon).apply { setOnAction { action.perform(paths.single()) } }
            }
            items.addAll(items.indexOf(open) + 1, fileActionItems)
            items.removeAll(actionItems)
            actionItems.clear()
            folderActionsFor(
                targets.map { FolderTarget(it.value, it.isDirectory) },
                host.projectFolder(),
                host.folderActions(),
            ).mapTo(actionItems) { entry ->
                MenuItem(entry.action.label).apply {
                    isDisable = !entry.enabled
                    setOnAction { host.runFolderAction(entry.action, host.targets().singleOrNull()) }
                }
            }
            items.addAll(items.indexOf(newFolder) + 1, actionItems)
            val formats = conversionTargetsFor(paths, Files::isRegularFile, host.conversionTargets())
            convert.items.setAll(
                formats.map { format ->
                    MenuItem(format).apply { setOnAction { host.convertFile(paths.single(), format) } }
                },
            )
            convert.isVisible = formats.isNotEmpty()
            open.isDisable = !state.open
            compare.isVisible = host.compareOffered()
            compare.isDisable = !state.compare
            newFile.isDisable = !state.create
            newFolder.isDisable = !state.create
            rename.isDisable = !state.rename
            delete.isDisable = !state.delete
            cut.isDisable = !state.cut
            copy.isDisable = !state.copy
            paste.isDisable = !state.paste
            paste.text = pasteItem.label
            history.isVisible = host.historyOffered()
            historySeparator.isVisible = host.historyOffered()
            history.isDisable = !state.history
            fileManager.text = host.fileManagerLabel(state.reveal)
            fileManager.isDisable = !(state.fileManager || state.reveal)
            terminal.isVisible = host.terminalOffered()
            terminal.isDisable = !state.terminal
            findInFolder.isVisible = host.findInFolderOffered() && state.findInFolder
        }
    }
}

/** A menu item showing [keys] (the explorer's key handler takes them, see [ShownKeys]) and running [action]. */
private fun shortcutItem(
    text: String,
    keys: KeyCombination,
    action: () -> Unit,
): MenuItem =
    MenuItem(text).apply {
        accelerator = ShownKeys(keys)
        setOnAction { action() }
    }

/**
 * The colour of a file action's icon: Modena's text colour over the item's background, the same as the item's text in
 * Modena and the dark theme (`theme.css`).
 */
internal const val FILE_ACTION_ICON_STYLE = "-fx-icon-color: -fx-text-background-color;"
