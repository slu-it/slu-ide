# File Explorer

**Module:** `modules/file-explorer` (package `dev.sluide.fileexplorer` and its sub-packages, [ADR 0055](../adr/0055-sub-packages-within-modules.md))

- `FileExplorerView` is a `TreeView<Path>` (Spring `@Component`). `open(root, extraRoots)` shows the project folder
  `root` expanded and after it each `ExplorerRoot(folder, label, folderIcons)` of `extraRoots` collapsed, as top-level nodes
  below a hidden tree root; `open(null)` clears the view. The window passes the scratches folder as "Scratches"
  ([scratch-files.md](scratch-files.md)); the explorer knows nothing about scratches.
  `ExplorerRoot.folderIcons` (`FolderIcons(top, closed, open)`, default `null` = the normal folder icons) replaces the
  icons of the root (`top`, expanded or not) and of every folder below it (`closed`/`open`); files keep their type
  icons, and the project tree is unaffected. The window uses it to colour the scratches (teal, `folder-edit` root).
  An extra root's folder must exist when `open` runs. Extra roots show their label instead of the folder name, with the full path as tooltip, and are
  loaded and watched once expanded.
- Generated folders and files ([ADR 0158](../adr/0158-hide-generated-folders.md), [0163](../adr/0163-hide-generated-files.md)) shown while the option is off or revealed:
  Material `folder-cog` (`folder-cog-outline` while expanded, muted grey) and the tooltip "Generated folder: <reason>.
  Hidden while Hide Generated Files is on" (a generated file such as `.DS_Store`: `file-cog`, "Generated file: ..."). A library folder that is also generated keeps the lock and gets both
  tooltip lines while "Open library code read-only" is on; with it off the folder shows the cog.
- Library folders ([ADR 0150](../adr/0150-library-code-read-only.md)): below a top-level node, a folder holding a
  `pyvenv.cfg` or named `__pypackages__` shows Material `folder-lock` (`folder-lock-open` while expanded, muted amber)
  and the tooltip "Library code (virtual environment): opens read-only" (or "(`__pypackages__`)"); the folders in it keep
  normal icons. Only while "Open library code read-only" is on (a change updates the rows at once), and never on the
  project or an extra root: a venv opened as a project opens editable. On a compacted row any folder of the chain
  counts (`__pypackages__/3.12`). The check (one file lookup per folder) runs when the folder's children are listed
  and again when the folder or its parent refreshes (`FileTreeItem.libraryKind`), not when a row is painted, so an
  expanded folder updates live; a folder that was never expanded and later gains or loses its `pyvenv.cfg` updates
  only on F5 or Refresh.
- `reveal(path, focus = false)` expands the top-level node holding `path` (the innermost one if they nest) and the
  folders down to it, loading them, then selects and scrolls to it; it takes the focus only if `focus`. It returns
  `false`, changing nothing, if no top-level node holds the path or it does not exist.
- Button bar (`ExplorerBar`, in the window above the tree, in both themes): icon buttons with tooltips, none
  focus-traversable. **Select Opened File** (Alt+F1, Option+F1 on macOS, shown in the
  tooltip) reveals the file of the selected editor tab with `reveal(path, focus = true)`: it expands, selects, scrolls
  and focuses the explorer; it is disabled while the tab has no file (terminal, diff, no tab) or the file lies under
  no top-level node (`canReveal`, a cheap check: it does nothing if the file is no longer shown, e.g.
  deleted outside the IDE). The same action is View → Select Opened File and "Select in Explorer" in a file
  tab's menu ([editor-tabs.md](editor-tabs.md)); the tree never follows the tabs by itself. **Collapse All**
  (`collapseAll()`, `tree/CollapseAll.kt`) collapses every folder of every top-level node: the project stays expanded
  (its first level visible), extra roots such as Scratches collapse; a selected row that becomes hidden moves to its
  nearest ancestor still shown, the focus stays. **Refresh (F5)** is the context menu's Refresh.
  **Compact Middle Folders** is a toggle button (shown pressed while on) for the setting of the same name, below.
  **Hide Generated Files** (eye-off, right after it) is the toggle of `explorer.hideGeneratedFolders`, see
  [generated-folders.md](generated-folders.md).
  [ADR 0095](../adr/0095-explorer-button-bar-and-select-opened-file.md). **Collapse** (chevron, at the right end of the
  bar) collapses the explorer column, below.
- Collapsing ([ADR 0104](../adr/0104-collapsible-file-explorer.md)): the window's left column (bar, tree and the
  [background tasks](background-tasks.md)) collapses to a narrow stripe at the left with the vertical label "Explorer";
  a click on it, or Enter or Space while it has the focus, expands it. View → Explorer (Alt+1, Cmd+1 on macOS) toggles
  it. Every window starts expanded; the state is not stored. The stripe cannot be widened by dragging its divider;
  expanding gives the column back the width it had, and a TODO panel keeps its width. Collapsing with the focus in the
  column focuses the editor, expanding focuses the tree. Select Opened File and "Select in Explorer" expand it first.
  `ExplorerPanel` and `WindowExplorer` (`ide.explorer`) build and fit it.
- Uses the explorer font from the settings and follows its changes ([settings.md](settings.md)).
- Width: the window starts the explorer as wide as the names (labels for extra roots) of the shown entries need, with
  their icons and indentation (`startWidth()`), but at least 12 and at most 24 times the explorer font size; without a folder it is
  12 times, and in a narrow window at most half of it. It gets this width when the window opens and when a folder
  opens in it. Resizing the window resizes the editor area; the explorer keeps its width until the divider is dragged,
  unless the window gets so narrow that the editor area cannot shrink any further. Later changes (expanding folders,
  another font) do not change it. A collapse keeps it until the column expands again.
- Shows everything: hidden files, dot-folders, nested folders. Only `.git` (folder, or file in worktrees and
  submodules) is left out, and generated folders such as `node_modules` and `build` and files such as `.DS_Store` while Hide Generated Files is on
  (the default; [generated-folders.md](generated-folders.md)).
- Folders are listed before files; each group is sorted by name, case-insensitively (`listDirectory`).
- Children are loaded lazily when a folder is first expanded (`FileTreeItem`), so large trees and symlink cycles
  are not traversed eagerly. Unreadable folders appear empty.
- Compact Middle Folders ([ADR 0096](../adr/0096-compact-middle-folders.md), on by default, the bar's toggle; stored
  for all projects and windows as `explorer.compactFolders` by `ExplorerSettings`): a folder that holds exactly one
  entry, a folder, is shown as one row with it, and so on down the chain: `src/main/kotlin` (`tree/FolderChain.kt`).
  The chain goes only through real folders (no links, neither the folder nor its entry), ends at a folder holding
  `.git` (a nested repository or submodule), at an unreadable folder and after 64 folders. It applies below every
  top-level node; a top-level row itself is never joined with its child. The row's value is the deepest folder, its
  `chain` all the folders; its tooltip is the deepest folder's full path, icon and markers are the deepest folder's.
  - As a target the row is the deepest folder: expanding, dropping, pasting, New File…/New Folder…, folder actions,
    Open in Terminal and Open in Finder go into `kotlin`.
  - As a source it is the whole chain, its first folder: Delete, drag move and copy, Cut and Copy act on `src`, and the
    questions name the row as shown ("src/main/kotlin").
  - Rename (F2) is described below.
  - Every middle folder is watched: a new entry in `src/main` turns `src/main/kotlin` into `src/main` with `kotlin`
    below it, and deleting it joins them again; a loaded folder left with only one subfolder joins it the same way. A
    folder that was never expanded is checked only when its parent is read again. A new row is expanded if all of
    its folders were: an expanded row that splits stays open in all its parts, a join is open only if every joined
    folder was (deleting `x.txt` from an expanded `src` holding a collapsed `main` gives a collapsed `src/main`). The
    selection stays on the same entry (a middle folder's compacted row). Building the rows reads up to two entries of
    each subfolder on every listing, on the JavaFX thread; in a huge, busy folder (`node_modules` during an install)
    or on a slow share that costs time, and turning the toggle off avoids it.
  - Toggling rebuilds the tree, keeping what was expanded and the selected entry selected (its compacted row if it
    became a middle folder). `reveal` and Select Opened File step through compacted rows; revealing a middle folder
    selects its row.
- The selection is multiple (Shift+click or Shift+Up/Down for a range, Shortcut+click to add or remove, Shortcut+A for
  all).
- Double-click on a file calls `onOpenFile` for that file; Enter with files selected (and the Open menu item) calls it
  for every selected regular file in row order (folders keep their expand behavior). `MainWindow` passes the
  file to the editor area, which opens it only if a file viewer accepts it ([editor-tabs.md](editor-tabs.md)) and moves
  the focus into it ([ADR 0050](../adr/0050-focus-when-a-file-tab-is-shown.md)).
- Changes on disk show up by themselves. Every loaded folder is watched ([file-watching.md](file-watching.md)), and
  so is every middle folder of a compacted row (`tree/TreeWatches.kt`); on a change `FileTreeItem.refresh()` re-reads
  the folder (for a middle folder the row's parent). Unchanged items are kept, so expanded folders stay expanded
  and the selection stays. A loaded subfolder that is deleted and recreated (e.g. `build/`) is watched again.
- Limitation: if a top-level folder itself (the project or an extra root) is deleted, its watch ends; recreated later,
  it is not watched again (it has no parent in the tree that would notice) until "Refresh"/F5 or reopening it. Watches
  belong to tree items, so a folder shown twice (an extra root inside the project) is watched by each.
- Manual refresh: "Refresh" in the tree's context menu, or F5, re-reads all loaded folders, checks again which of
  their files can be opened (icons) and renews their watches.
- Show History in the context menu, while the window offers it (`showHistory`; enabled by `canShowHistory`, never for
  folders or the empty area), opens the file's history in the git log area ([file-history.md](file-history.md)).
- Icons ([ADR 0012](../adr/0012-file-icons.md), `FileIcon`/`fileIconFor`, now in the `file-icons` module,
  [ADR 0047](../adr/0047-module-dependencies-and-shared-modules.md)): open or closed folder; for files, every
  file type icon of Material Design Icons: languages (the code viewer types plus C/C++/C#, Go, Rust, Ruby, PHP, Swift,
  CSS/Sass, shell, SQL and KQL (`.kql`, `.csl`) with the database icon, …, and a generic code icon for other
  languages), tools (Docker, Gradle, Node.js, Git, Terraform, Azure for Bicep (`.bicep`, `.bicepparam`), Make, …),
  AsciiDoc (`.adoc`, `.asciidoc`; a red document-with-pencil icon; `.asc` is a PGP key, not AsciiDoc),
  documents (PDF, Word, Excel, PowerPoint, CSV), media (images, video, audio, fonts, 3D/CAD),
  archives, packages, installers (Android, Apple, Windows), settings/keys/certificates/lock files, and an API icon
  for HTTP client requests (`.http`, `.rest`; [http-client.md](http-client.md)). Each `FileIcon`
  lists its file names (e.g. `Dockerfile`, `package.json`, `LICENSE`), which win, and its extensions, all
  case-insensitive. Any other file gets a document icon if a viewer can open it (`canOpenFile`, set by `MainWindow` to
  `EditorArea.canOpen`) and a "?" file icon if not (binary); the answer is cached and asked again when the file
  changes, or for every file of a folder that lost events or on a manual refresh. Colours per type or family in
  `file-icons.css` (`FILE_ICONS_CSS`), light and dark; the git log's changed files use the same icons
  ([git-log.md](git-log.md)); the icon size follows the explorer font.
- Markers (`FileMarkers` of `FileMarker`s): a colour for the name and coloured bubbles after it, asked from the
  `markers` callback for each shown entry and again after `refreshMarkers()`. `MainWindow` uses them for the git
  status ([git-status.md](git-status.md)); `onFilesChanged` reports changes on disk and manual refreshes so the status
  follows. On the selected row the name has the selection's text colour, so it stays readable, and bubbles get a ring
  in that colour. Colours light and dark in `file-explorer.css`.
- File operations ([ADR 0024](../adr/0024-file-operations-in-the-explorer.md), `FileOperations`), from the context
  menu (`actions/ExplorerMenu.kt`) of the selected entries (right-click, or the context-menu key) or of the empty area
  below the entries, which stands for the project folder. A right-click on a selected row keeps the selection and the
  menu applies to all of it; on another row it is for that row alone. `menuState` decides which items are enabled:
  - Open (first item) opens every regular file among the targets, in row order, skipping folders; enabled when there
    is at least one.
  - File actions (`FileAction`: label, optional icon, `appliesTo`, `perform`; set by the window as `fileActions`)
    follow Open. They are listed only when the menu is for exactly one regular file they apply to
    (`fileActionsFor`), never disabled, and run on that file. Their icons take the colour of the menu's text,
    in both themes and on the highlighted item (an inline style: the menu does not see the explorer's
    stylesheets). The window adds **Open in Default App** (open-in-new icon; every file without the
    executable bit, first of the file actions), which opens the file in the system's default app through the
    window's `openWebPage` (a file with unsaved changes asks first: Save and Open, Open Saved Version, Cancel), and
    **Run** (play icon) for files whose viewer can run them, e.g. shell scripts: it opens the file's tab and runs it
    there ([shell-scripts.md](shell-scripts.md)), and **Run Tests** after Run for a `.rs` file in a Cargo package
    ([rust.md](rust.md#running-tests)) or a Python test file ([python.md](python.md#running-tests)). A folder's menu
    has **Run Tests** too, for a folder in a Cargo package or workspace or in a Python project; where both apply it has
    **Run Rust Tests** and **Run Python Tests** instead. Neither changes anything in the tree. Open in Default App is not offered for executable files, as macOS
    runs them in Terminal (gradlew, scripts, `.command`); known limits: on macOS `.jar` and `.terminal` files still
    run in their default handler, and when no app is registered for the type, or the file is gone, nothing happens
    and no message is shown (`showDocument` reports no failure).
  - Compare Files follows, only while the window sets `compareFiles`: enabled for exactly two regular files, which it
    passes in tree order (the upper row first, however they were selected); the window shows them side by side
    ([file-comparison.md](file-comparison.md), [ADR 0113](../adr/0113-comparing-two-files.md)). The item shows
    Shortcut+Shift+D, which in the explorer compares two selected files and is otherwise left to View → Show Changes.
  - Convert to ▸ follows, a submenu shown only for exactly one regular file for which the window's `conversionTargets`
    hook returns format names (the data formats other than the file's own); choosing one calls `convertFile(file, name)`
    ([converting.md](converting.md), [ADR 0115](../adr/0115-converting-tool.md)).
  - Cut, Copy and Paste follow, in a group of their own, showing their keys (Shortcut+X / C / V); see Copy, cut and
    paste below. Copy is enabled for at least one target (also a top-level folder), Cut when all targets can be changed
    (as Delete), Paste when the clipboard holds files, text or an image and there is one folder to paste into (the item
    reads "Paste Text" for text without files and "Paste Image" for an image without files or text): the clicked folder,
    the folder of the clicked file, or the project folder on the empty area; not for several entries, not into a folder
    being deleted (`ExplorerCopies.pasteItem`, the same decision as the paste, from one read of the clipboard per menu
    show).
  - New File… / New Folder… create an empty entry in the clicked folder or, on the empty area, in the project folder.
    They are enabled for exactly one folder (also a top-level one) or the empty area while a folder is open; disabled
    on a file and for several entries. A new file is opened. The name may be a path (`a/b/c.txt`, `/` also `\` on Windows):
    missing folders are created top-down, the tree expands to the result and selects it; a trailing `/` in New File…
    creates folders only, nothing is opened. Rename takes single names only
    ([ADR 0094](../adr/0094-paths-in-new-file-and-folder.md)).
  - Folder actions (`FolderAction`, set by the window as `folderActions`) follow New Folder…, e.g. "New HTTP Client
    Setup" ([http-client.md](http-client.md)). They run on the same folder and are enabled like New File…; the file an
    action returns is selected (if it is in that folder) and opened, the folder is expanded and read again, a note it
    returns is shown, and an IOException is shown as an error. A folder action may apply to some folders only
    (`appliesTo`): it is then hidden, not disabled, on every other target; for the empty area it is asked about the
    project folder. A result of `FolderActionResult.NONE` leaves the tree as it is (no expand, no re-read).
  - Rename… (F2) works on exactly one entry that can be changed and renames within the same folder; the dialog starts
    with the name, its base name (before the last dot, not a leading one) selected. A folder keeps its content and
    stays expanded. Changing only the case of a name works on case-insensitive file systems. On a compacted row the
    dialog shows `src/main/kotlin` with the last name selected: any of the names may change, each checked in its own
    folder, but folders cannot be added or removed (the same number of names); the changed folders are renamed in
    place, the deepest first, each reported through `onMoved`; the first failure stops the rest and is shown.
  - Delete… (Delete, or Cmd+Backspace on macOS / Ctrl+Backspace elsewhere) works on all selected entries when all can
    be changed; a compacted row deletes its first folder with everything in it. Entries at or below another selected
    one are left out. One confirmation: for one entry it names it, for
    several it says "Delete N entries?" and lists the first ten names (folders "and everything in it", then "and N
    more"); it counts the files with unsaved changes over all entries and says that nothing is moved to the trash.
    Cancel is the default button. If the selection lay in the deleted entries, the first remaining row after them (or
    the nearest before, or the folder) is selected at once. Deleting runs in the background, in row order, so a large
    folder does not block the IDE; meanwhile the entries, and the folders holding them, cannot be renamed, deleted or
    moved, and nothing can be moved into them. Entries that became
    something else while asking (e.g. a file a folder) are not deleted and reported in one error; the others are. A
    failed delete stops at the first entry it cannot delete (later ones are not tried) and can leave a folder partly
    deleted; the error is shown, `onDeleted` is called for every entry deleted completely, not for the failed one.
  - Show History is enabled for exactly one file (`canShowHistory`), never for folders, several entries or the empty
    area.
  - "Open in Finder" (macOS, `open <folder>`), "Open in Explorer" (Windows, `explorer.exe <folder>`) or "Open in File
    Manager" (otherwise, `xdg-open <folder>`), in its own group before Refresh (`actions/SystemFileManager.kt`).
    Enabled like New File…: one folder (also a top-level one) or the empty area while a folder is open, which stands
    for the project folder; disabled on several entries. The command is started and not waited for, its
    output is discarded and its exit code ignored (`explorer.exe` returns 1 on success); if it cannot start, the
    IOException is shown as an error. It uses `ProcessBuilder` instead of `HostServices` (on Linux it can fall back to
    a web browser) or `java.awt.Desktop` (it would start AWT next to JavaFX on macOS). Known limitations: on macOS,
    `open` launches bundle folders (e.g. `Foo.app`, `Foo.xcodeproj`) instead of showing them. On Windows,
    `explorer.exe` misreads folder paths containing commas and opens a default location.
  - The module's root package exposes `openInFileManager(folder)` and `fileManagerName` (`FileManager.kt`) for other parts
    of the app: Help → Reveal Diagnostics Folder uses them.
  - On exactly one regular file the same item reads "Reveal in Finder" / "Reveal in Explorer" / "Reveal in File
    Manager" and shows the file selected in its folder ([ADR 0093](../adr/0093-explorer-open-in-terminal-and-reveal.md)):
    macOS `open -R <file>`; Windows `explorer.exe /select,<file>` (one argument; **untested on Windows**, the comma
    limitation applies too); Linux asks the file manager over D-Bus (`dbus-send --session --print-reply
    --reply-timeout=5000 --dest=org.freedesktop.FileManager1 … ShowItems array:string:<file URI> string:`, commas in
    the URI as `%2C`, since `dbus-send` splits array values at commas) and, if that cannot start, exits non-zero or
    gets no reply within 5 s, falls back to `xdg-open <folder of the file>`. The D-Bus call runs on a background thread,
    since its exit code is needed; `xdg-open` is only started, not waited for, so only a failure to start it is shown
    (as the same error).
  - Open in Terminal, after the file-manager item, only while the window sets `openInTerminal`: for exactly one
    folder (also a top-level one) the shell starts in it, for exactly one regular file in its folder, on the empty
    area (while a folder is open) in the project folder; disabled for several entries. It opens a normal terminal tab
    as Terminal → New Terminal does ([terminal.md](terminal.md)); if the shell cannot start, the same error is shown.
  - Find in Folder…, right after Open in Terminal, only while the window sets `findInFolder` and exactly one folder
    is selected (a top-level row counts, a compacted row stands for its last folder); otherwise it is left out. It
    shows Shortcut+Shift+F, which the window's Navigate menu owns, and opens Find in Files for that folder, see
    [find-in-files.md](find-in-files.md). `focusedFolder()` gives the window that folder while the tree has the focus.
  - Refresh is always enabled.
  - The name dialog checks the name while typing (not empty, no `/`, `\` or NUL, not `.`/`..`, no leading or
    trailing whitespace, no characters the file system cannot store, not taken, on case-insensitive file systems also
    not in another case) and keeps OK disabled while it shows a problem.
    In New File… / New Folder… the same rules apply to every part of a path; no empty part (`a//b`, leading `/`), a
    folder on the way must be a folder. Errors on disk (e.g. permissions) are shown in an error dialog.
  - The result shows at once, without waiting for the folder's watch, and is selected. Rename and Delete are disabled
    on every top-level node (the project folder and the extra roots).
  - For open tabs, `onMoved(from, to)` reports renames and moves (below), `onDeleted(path, unsaved)` deletions with the files the
    confirmation counted as lost, and `unsavedUnder(path)` is asked for the files with unsaved changes. `MainWindow`
    connects them to the editor area ([editor-tabs.md](editor-tabs.md)): tabs of a renamed file, or of the files in a
    renamed folder, stay open at the new path with their unsaved changes; the confirmation of a delete counts the
    unsaved files at or below the entry, and once it is deleted their tabs and those without unsaved changes close
    without asking again. Files edited after the confirmation keep their tabs, showing the file deleted.
  - `MainWindow` also carries the per-file project data (such as the argument histories of runs) along: a rename or
    move re-keys the data of the entry and everything under it, also of files that are not open, before the tabs
    follow; a delete drops it ([ADR 0091](../adr/0091-argument-history-of-runs.md)).
- Moving by drag and drop ([ADR 0073](../adr/0073-explorer-multi-selection-and-moving.md), `tree/TreeDragAndDrop.kt`,
  `actions/ExplorerMoves.kt`, `FileOperations.move`):
  - A plain mouse drag within the explorer (not the platform's drag and drop, which on Linux left the confirmation
    without mouse input; ADR 0073): press a row and move 5 px with the button down. Dragging a selected row drags the
    whole selection (the press keeps it), another row only itself (and selects it); a press and release without
    moving that far stays a click. Top-level nodes and entries being deleted or holding one being deleted cannot be
    dragged; entries inside a dragged folder go along with it. A compacted row is dragged as its first folder and,
    as a drop target, receives the entries in its deepest folder.
  - The pressed row's icon and name follow the pointer, slightly below and to the right of it, in the explorer font on
    a small framed box (`.explorer-drag-image`, readable in both themes); with several entries a "+N" badge in the
    accent colour counts the others (entries inside a dragged folder not counted). Over a target the cursor is a
    closed hand. Escape, another mouse button (over the explorer no context menu opens), the explorer losing the focus (a drag takes
    it), opening another folder or releasing anywhere else cancels; a drag that ends without a move selects the
    dragged entries again. A drag never counts as a click on its release, and the rest of a press that cancelled it
    does nothing.
  - Drop targets are folder rows of any top-level node, so entries move into and out of Scratches too, and the empty
    area below the rows, which stands for the project folder. File rows, the scroll bars, a dragged folder and the
    folders inside it, the folder all dragged entries are in already (`canDrop`), and a folder being deleted or
    inside one refuse the drop. Nothing is dragged in from or out to other applications or windows; files come in and
    go out over the clipboard instead (Copy, cut and paste, below).
  - Copying by drag ([ADR 0092](../adr/0092-explorer-copy-cut-paste.md)): holding Option (macOS) or Ctrl (Windows,
    Linux) at the release copies the entries instead of moving them. Like in the Finder the modifier can be pressed or
    released during the drag, with or without moving the mouse; the drag image shows a round green "+" badge
    (`.explorer-drag-copy`, next to the accent-coloured "+N" count) while copying, and the target is checked again. On Windows and
    Linux Ctrl with the press stays multi-selection, so Ctrl must be pressed after the drag has started. A copy may
    also be dropped into the folder the entries are in (they get `-copy` names); a source or a folder inside one is
    still refused. The drop asks "Copy N entries to “folder”?" (`ExplorerCopies.copyDrop`), listing renamed entries and
    files with unsaved changes, Cancel the default; Escape and the other cancels work as for a move.
  - Onto an editor ([ADR 0206](../adr/0206-markdown-editing-helpers.md)): while the pointer is outside the tree, the
    drag goes to the editor under it (either side of the split area) through `FileExplorerView.dragOutside`, which the
    window sets. The editor shows an insertion caret where it would take the entries, and a release there hands them
    over: a Markdown source inserts links; other editors take nothing unless a feature registers a drop handler. Over
    the rest of the window, or an editor that takes nothing, there is no target. The release outside moves and copies
    nothing; Escape cancels as before. Nothing is dropped from the operating system.
  - The target row is framed and tinted in the accent colour (`:drop-target`, `file-explorer.css`, light and dark); on
    the empty area the project row is marked. A collapsed folder held under the pointer for 700 ms expands. Near the
    top or bottom edge (within a row) the tree scrolls while the pointer stays there; the row scrolling under the
    pointer becomes the target.
  - Every drop asks first, in a dialog (`MoveConfirmation.kt`, Cancel the default button): "Move “a.txt” to
    “folder”?" with "From “project/src” to “project/folder”." (folders with their top-level folder), or "Move N
    entries to “folder”?" listing the first ten names. The dialog opens after the release has been handled
    (`Platform.runLater`).
  - Names that exist in the target already (also in another case on case-insensitive file systems, also a dangling
    link) are never replaced: the question says which are skipped and its button reads "Move the others"; if every
    entry clashes, an error says so and nothing moves.
  - The entries are moved in order on the JavaFX thread. Each move checks again that the name is free and the entry
    still there; the first failure stops the rest and is shown, earlier moves stay. A delete started while asking
    stops it before anything moves. Moves are renames only: a link is moved itself, not its target, and nothing is
    moved to another drive, neither a file nor a folder ("it cannot be moved to another drive"; no copy and delete).
  - Afterwards the source folders and the target are read again, the target is expanded, and the moved entries are
    selected (the view scrolls to the first); a moved folder that was expanded stays expanded.
  - Open tabs follow: every move is reported through `onMoved(from, to)`, as for a rename, so tabs of a moved file or
    of the files in a moved folder stay open at the new path with their unsaved changes.
  - `FileExplorerView.move(items, folder)` runs the same flow without a gesture (tests).
- Copy, cut and paste ([ADR 0092](../adr/0092-explorer-copy-cut-paste.md), `ExplorerClipboard.kt`,
  `actions/ExplorerCopies.kt`, `FileOperations.copy`), with Shortcut+C / X / V in the explorer or the context menu:
  - Copy (Shortcut+C) puts the selected entries on the system clipboard as files (`DataFormat.FILES`) and as their
    absolute paths, one per line, as text. Entries inside another selected folder go along with it. A file manager
    pastes them (Cmd+V in the Finder, also from another window or after leaving Thoreau), and files copied in a file
    manager paste in Thoreau. Copy ends a pending cut.
  - Paste (Shortcut+V) goes into the single selected folder, the folder of the single selected file, or the project
    folder when nothing is selected (in the menu: the empty area); nothing for several selected entries, for a folder
    being deleted or without files on the clipboard. Each file or folder is copied in clipboard order: under its own
    name if free, else with `-copy`, `-copy2`, `-copy3`, … (the first free one) before the first extension, a leading
    dot not counting and folders taking it at the end: `notes.txt` → `notes-copy.txt`, `archive.tar.gz` →
    `archive-copy.tar.gz`, `.env.local` → `.env-copy.local`, `Makefile` → `Makefile-copy`, folder `my.dir` →
    `my.dir-copy`. A copy of a copy counts on: `notes-copy.txt` → `notes-copy2.txt`. Names count as taken in any case,
    so no copy differs from an entry only in case. Pasting into the entry's own folder makes such a copy; entries of
    the same name from several folders get suffixes in order.
  - Text on the clipboard without files is pasted as a new file ([ADR 0188](../adr/0188-paste-clipboard-text-in-the-explorer.md),
    `actions/ExplorerTextPaste.kt`, `actions/PasteTextDialog.kt`, `actions/PasteTextName.kt`): same keys and target
    folder, the item reads "Paste Text". Precedence: files, then text (not blank), then an image, so a spreadsheet range
    (text and image) pastes as text and a screenshot as a PNG. The type of the text is detected in the background
    (`text-types`, [ADR 0187](../adr/0187-text-type-detection.md); `FileExplorerView.textTypes`, which `ide` sets with
    Converting's data formats too: JSON, YAML, TOML, Properties, CSV, TSV, cURL and HTTP requests; most prose, a bare
    URL and flat `key: value` YAML stay Plain Text `.txt`, the known limits are in ADR 0187).
    A "Paste Text" dialog asks for a name, prefilled `pasted-yyyy-MM-dd-HHmmss` in local time and selected, and a type:
    a combo box of all types with their file icons, the detected one marked "· detected" and preselected, "No
    extension" last. The extension is always appended (`config.yaml` as JSON is `config.yaml.json`), "No extension"
    keeps the name; the dialog says `Saved as “…”.`, checks the final name like New File (a `/` path creates missing
    folders, a taken name or a name ending with `/` is refused, changing the type checks again). The text is written
    as it is (UTF-8, line endings kept) in the background with `CREATE_NEW`, like the image; afterwards the file is
    selected and opened. Cancel writes nothing.
  - An image on the clipboard (a screenshot, a copied image region) without files or text is pasted as a PNG file
    ([ADR 0167](../adr/0167-paste-clipboard-image-in-the-explorer.md), `actions/ExplorerImagePaste.kt`,
    the module `clipboard-images`: `SystemClipboardImages`, `pngBytes`): same keys, menu item ("Paste Image") and target folder. Files and text win: with files on
    the clipboard (Finder puts an icon image beside copied files) the files are pasted. A "Paste Image" dialog asks for
    the name, prefilled `pasted-yyyy-MM-dd-HHmmss.png` in local time, checked like New File (a `/` path creates missing
    folders, a taken name is refused). `.png` is appended unless the name ends with it in any case, and the dialog says
    `Saved as “diagram.png”.` below the field. The pixels are read before the dialog, the PNG (lossless, transparency
    kept, the image's own pixel size) is encoded and written in the background with `CREATE_NEW`; a name taken
    meanwhile is an error and the file stays. Afterwards the file is selected and opened. An unreadable image shows
    "The clipboard image could not be read." and asks nothing. Cancel writes nothing.
  - No question for a paste, unless files with unsaved changes are among the copied entries (also inside a copied
    folder): then one dialog names them and says the copies get what is saved (Copy / Cancel, Cancel the default).
  - Copies are made in the background, so a large folder does not block the IDE: folders with everything in them,
    links as links (never followed), permissions such as the executable bit and modification times kept, also to
    another drive. Nothing is ever replaced: a name taken while copying makes it take the next one. A folder pasted
    into itself or a folder inside it is refused with an error before anything is copied, also one reached through a
    link inside it (compared as real paths). Entries gone from the disk
    are reported and the others copied; the first failure stops the rest and is shown, what was copied stays.
    Afterwards the target folder is read again and expanded, and the copies are selected.
  - Cut (Shortcut+X) works when every selected entry can be changed (as Delete): it puts the same content on the
    clipboard and marks the entries as cut, their rows dimmed (`:cut`, `file-explorer.css`). Paste then moves them
    instead of copying: without a confirmation, but names taken in the target are skipped after the question of drag
    moves ("Move the others" / Cancel; an error if all are taken), never replaced; moves as by drag and drop (renames
    only, `onMoved`, tabs follow, no other drive). Cut entries gone from the disk are reported, the others moved. After
    a paste that moved something the mark and the clipboard are cleared; after Cancel, every name taken or a failure
    before the first move the entries stay cut. Pasting them into their own folder does nothing. The mark
    (`ExplorerClipboard`, a singleton bean) is shared by all windows, so entries cut in one window move when pasted in
    another (only the pasting window reports the moves; the other sees them as changes on disk). Escape in the explorer
    (not during a drag) cancels a cut and clears the clipboard if it still holds the cut entries.
  - The mark holds only while the clipboard holds exactly the cut files. JavaFX reports no clipboard changes, so it
    is checked when the explorer or its window gets the focus, when the menu opens and before a paste; copying
    anything else (also in another application) undims the rows then and makes the next paste copy. A file manager
    pasting cut entries copies them (its own rule).
  - The menu items show the keys without being accelerators: a control's context-menu accelerators would apply to the
    whole window and take Shortcut+C from the editor and the terminal. The explorer's key handler
    (`ExplorerKeys.kt`) takes the keys while it has the focus.
  - Project data (such as the argument histories of runs) is not carried over to copies.

## Search

A field above the tree (`search/ExplorerSearchBar`, placed by the window's `ExplorerPanel` between the button bar and the
tree; magnifier, prompt "Search files", a status line under it that takes no room while empty) filters the tree by
file and folder names, in every top-level node ([ADR 0176](../adr/0176-explorer-search.md)). Disabled while the explorer
has no roots.

- **Text**: under 3 characters nothing is searched (status "Type at least 3 characters"; an empty field shows no status);
  from 3 on, typing is debounced (250 ms) and a background walk reads the disk with the tree's own listing rule (Hide
  Generated Files, never `.git`, symlinked folders not followed). Case-insensitive; a text without `/` matches the
  name, with `/` the path relative to the root (`main/App` finds `src/main/App.kt`, a leading `/` means "a name
  starting with": `/build`). Status: "Searching…", "No matches", "1 match", "N matches", "First 100 matches, type more
  to narrow" at 100 matches; when the walk stopped after 200 000 visited entries with fewer, "N matches in the first
  200 000 entries, type more to narrow". Searching again after a change keeps the count until the new result.
- **Result**: the matches with their folders expanded. A matched folder holding no further match shows collapsed and
  its whole content when expanded; a matched folder holding further matches is expanded like the other folders on the
  way and shows only the matches inside (searching `app` lists the package folder `app` expanded with `App.kt` and `AppConfig.kt`,
  not its other files). A compacted row is decided by what lies below its last folder. The matching part of each name is highlighted (`explorer-search-hit`).
- **Clear** (Escape, empty field, under 3 characters): the folders expanded before the search expand again and the
  selection stays selected and visible; the focus does not move.
- **While searching**: Select Opened File, Select in Explorer and entries the explorer created, renamed, pasted or moved
  join the results and are selected, until the text changes. Files changing in loaded folders, F5 / Refresh and toggling
  Compact Middle Folders or Hide Generated Files search again, keeping selection and extras.
- **Keys**: Shortcut+F in the tree focuses the field and selects its text (a click does too; Tab does not stop there,
  so a window starts with the focus on the tree). In the field: Escape clears the text, or
  focuses the tree when it is empty; Down selects the first match and focuses the tree; Enter opens the first matching
  file, or selects the first match when only folders match. Both wait for the results of the text typed so far. Opening other roots (another project) clears the field.
- **Code**: `search/ExplorerSearch` (state: minimum, debounce, stale results, status; unit-tested), `NameQuery` and
  `searchNames` (match rule and walk), `ExplorerSearchWiring` (view wiring), `tree/TreeSearch` and `TreeSearchFilter`
  (the filter inside the lazy tree), `tree/PathCell` (highlight).
