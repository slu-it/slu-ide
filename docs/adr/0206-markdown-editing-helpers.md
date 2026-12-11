# 0206. Markdown editing helpers

- Status: accepted; amends [0073](0073-explorer-multi-selection-and-moving.md), [0108](0108-code-editor-extensions-and-context-menu.md), [0141](0141-editor-api-for-language-features.md), [0145](0145-code-intelligence-module.md), [0167](0167-paste-clipboard-image-in-the-explorer.md); amended by [0207](0207-toolbar-groups.md) (the toolbar), [0211](0211-shared-markup-editing-library.md) (the syntax-neutral parts moved to `markup-editing`), [0213](0213-status-line-of-text-editors.md) (the word count is the status line's words metric); see [0128](0128-read-aloud-in-editors.md)
- Date: 2026-12-07

## Context
The Markdown source gets editing helpers: formatting actions that select what they wrapped, list continuation and
table navigation on Enter and Tab, pasting images from the clipboard and dropping files from the explorer as links. They
are a language extension ([ADR 0108](0108-code-editor-extensions-and-context-menu.md)), so everything they need of the
editor has to be on `ExtensibleCodeEditor` and `FileView`, feature-neutral, without editor-core knowing Markdown.
What the extension point lacked:
- `applyEdits` moves the caret with the text, but a toggle such as Bold must select the word it wrapped, as one undo
  step, and undoing it must give the old selection back; RichTextFX's undo puts the caret after the last change it
  reverts.
- Key bindings were event filters in the order added. A Markdown Enter or Tab added before the completion popup's would
  take Enter and Tab from the open popup, and the order in which extensions attach is not defined.
- Paste went straight to RichTextFX: an extension could not paste an image, nor offer Paste in the menu while the
  clipboard holds only an image.
- Nothing in a code editor took files dragged from the explorer.
- An extension's toolbar buttons must follow whether the editor can be edited (read-only file, Read Aloud's `lock()`),
  which `canApplyEdits` tells only when asked.

## Decision
The editor-core part; the Markdown parts are the sections after it.

All new members have interface defaults (doing nothing, or `false`), so the fakes in tests compile; FX thread.
- **Selection after edits:** `applyEdits(edits, selection)` applies the edits like `applyEdits(edits)` (one multi-change,
  one undo step, `\n` line breaks, `false` while the editor cannot be edited), then selects `selection` (offsets in the
  text after the edits; anchor at its start, caret at its end) and keeps the caret in view. Undoing exactly that step
  restores the selection before it and redoing it the one after it; undoing or redoing any other step keeps
  RichTextFX's caret. `UndoSelections` knows the step by the change the undo manager holds for it, by identity: an undo
  that started with the step as `nextUndo` and ends with it as `nextRedo` undid it, and the reverse redid it. Edits
  that change nothing make no undo step and record none. It remembers the last 100 such steps and forgets them when
  the view is wiped.
- **Key-binding priority:** `addKeyBinding(keys, first, action)`. All bindings are one key-press filter of the text area
  over two ordered lists (`KeyBindings`): those added `first` before all others, each group in the order added. Popup
  keys are `first` (`CaretPopup`, the completion's, the signature help's and the hover's Escape), so an open completion
  keeps Enter, Tab and Escape whatever attached first. Among them the order is the features' order in `BuiltInFeatures`
  (completion's note, then signature help, then hover) before a shown popup's keys, so the first Escape still closes the
  signature help, the next the completion. The filter comes before the filters of `addEventFilter`; before, a binding and such a
  filter were asked in the order added. Consumed presses are skipped, a handled press consumes its key typed, a throwing
  action counts as not handled, as before.
- **Paste handlers:** `addPasteHandler(PasteHandler)`. Every paste the user starts (Shortcut+V, Shift+Insert and the
  Paste key, as RichTextFX binds them, and the context menu's Paste) asks the handlers in order while the editor is
  editable; the first that returns `true` took it, else the editor pastes the clipboard's text. Handlers read the
  clipboard themselves. The menu's Paste is enabled when the editor is editable and the clipboard holds text or a
  handler's `canPasteWithoutText()` is true (`menuStates`).
- **File drop:** `FileView.fileDrop: FileDropTarget?` with `dragOver`, `dragExit` and `drop` in screen coordinates, so that
  whoever owns the drag (the explorer, through `ide`) needs no node of the view. The code editor's target
  (`CodeEditor.fileDrop`, never `null`, and the plain code view's `fileDrop`) takes drops while a handler of
  `addFileDropHandler` is added and the text is editable, and only over the shown text area; otherwise `dragOver` is
  `false` and no caret shows. Disposing the view hides a shown insertion caret. The point maps to the nearest insertion offset (RichTextFX
  `hit`). The insertion caret is an extra RichTextFX `CaretNode` (class `drop-caret`, the caret's colour, not blinking):
  the real caret and the selection stay until a handler edits; a taken drop focuses the editor. The handler inserts what
  it wants itself, with `applyEdits`.
- **Editability:** `editableProperty`, `canApplyEdits` as it changes (the text area's `editable`, which the view sets
  from read-only and the locks); the default is a `ConstantValue` (ADR 0180).
- **Text shown:** `textShownProperty`, whether the text area is in a scene (`false` in the preview-only mode of a preview
  view or in a tab not shown); default a `ConstantValue(true)`. Items that edit the text hide with it.

## Markdown editing actions
- **Route:** `MarkdownEditingContribution` (a public `@Scope("window")` `IntelligenceContribution` in the root package of
  `markdown-editor`, so `ide` finds it by component scan like `JsonYamlContribution`) adds `MarkdownEditingExtension` as
  an editor extension. The extension attaches to files named `.md`, `.markdown` or `.mdx` (any case), not to confidential
  content. `markdown-editor` depends on `editor-intelligence` through `api` for that.
- **Layers:** the pure functions of the `editing` package return a `TextChange`; `MarkdownActions` reads text and
  selection from an `EditingTarget` (an FX-free interface the extension implements over `ExtensibleCodeEditor`),
  applies the change with `applyEdits(edits, selection)` (one undo step) and returns whether it handled its trigger.
  `MarkdownToolbar`, `MarkdownMenus` and the key table of the extension only call the actions.
- **Hooks for later parts:** `MarkdownEditingParts` carries `tableKeys`, `insertTable`, `insertImage`,
  `insertItems` and `extraMenuItems`. The Image and Table buttons show only while their hook is set, and the Insert
  submenu while a hook is set or `insertItems` gives entries; the table popup is anchored at the Table button, or at
  the editor's text area when opened from the menu (then it opens at the caret).
- **Key dispatch:** one binding each for Enter, Tab and Shift+Tab. Order: the popups' `first` bindings, then the table
  keys, then the lists (`continueList` only without a selection, `indentListItems`), then the editor's own input map; a
  step that does not apply returns false. Shift+Enter is bound by nobody.
- **Read-only:** the buttons and the Heading menu follow `editableProperty`; the context menu's submenus are disabled
  with "(not editable)" in the label; every key and the paste handler return false, so the editor treats the key as
  usual.
- **Links:** the clipboard text is read through a seam, and used as the destination when it is a URL. A URL pasted
  over a selection becomes a link through a `PasteHandler`; without a selection, with other text, or when the selected
  text is itself a URL (the pasted one replaces it) the editor pastes.
- **Windows:** AltGr reaches JavaFX as Ctrl+Alt, so the Shortcut+Alt keys (link, toggle task, headings) are not bound
  there (`isBound`); the toolbar and the menus have the actions. The platform is a constructor seam.
- **Order:** `ide` adds Read Aloud's extension after the contributed ones, so the Markdown group comes before its
  controls in a Markdown view's toolbar. The groups show only while the text shows (`textShownProperty`).
- **Toolbar:** one `ToolbarGroup` of four subgroups (amended by 0207: it took the look of the shared toolbar
  stylesheet, `markdown-editing.css` is gone, and a narrow toolbar shows a "Format" dropdown instead); the buttons are
  icon-only, never take the focus and have tooltips with the key.

## Tables
- **Recognition:** a table is a commonmark `TableBlock` of the preview's own parse (`MarkdownRenderer.parse` with front
  matter); its source spans give each line and where its content starts. So the editor aligns exactly what the preview
  shows as a table: fenced and indented code, HTML blocks, headings and under-indented list lines never are, and a table
  in a quote or a list item keeps every line's prefix (`> `, indentation, a list marker) as written. Rejected: a line
  scanner of our own, which would disagree with the preview at the edges (a pipe line in a list continuation, a table
  interrupted by a heading).
- **Alignment only on request:** Tab, Shift+Tab, Enter, the Table menu's actions and Reformat align the table, each as
  one `applyEdits` step together with the caret move; typing never moves text (live alignment while typing is out of
  scope in this round).
- **Width rule:** East Asian wide and fullwidth characters and emoji count as 2 columns, combining marks as 0, every
  other code point as 1. A sequence joined by zero-width joiners counts as the sum of its parts (a known limit: no
  grapheme clustering). Columns are at least 3 wide (`---`).
- **Ragged rows** with more cells than the header widen the table with empty header cells, so that no text is lost
  (the preview drops them); shorter rows are padded. **Separators:** only `\|` is no cell separator; a pipe in a code
  span separates, as commonmark-java and GitHub do.
- **Keys** (`MarkdownTableKeys`, the `TableKeys` of the extension, before the lists): the caret is the selection's
  end, where `applyEdits` leaves it after Tab selected a cell; a selection counts only while it lies inside one table,
  so that Tab over lines reaching out of a table indents them as the editor does. Enter at the very start of the
  header line returns null: the editor's Enter pushes the table down, the only way to write above a table at the
  document's start; Shift+Enter (the editor's plain new line) is the way out of a table.
- **Table menu** (`tableMenu`, an FX-free model of ids, labels and enabled states with the change per action, and
  `tableMenuItems`, the menu built from it): shown only while the caret is in a table; what the table functions refuse
  is disabled with the reason in the label (Delete Row on the header or the delimiter row, Delete Column on the only
  column), and the submenu as a whole while the editor cannot be edited, as the Format submenu. Format Table, Align
  Column and Sort by Column keep the caret at its place in its cell's text (`keepingPlaceInCell`: the offset from the
  start of the trimmed cell text, clamped to it; 0 in the delimiter row), as moving it is not their point; the table
  functions themselves put it at the cell's start.
- **Reformat:** `MarkdownTableFormatSource` (REFORMAT only), registered by the contribution for `.md`, `.markdown` and
  `.mdx`; its handle is the contribution's. It answers the whole text and lets the editor shrink the edit
  ([ADR 0198](0198-format-sources.md)); a caret in an aligned table keeps its place in its cell's text, as Format
  Table keeps it, elsewhere it moves with the text. The contribution's `contribute(window)` forwards to an internal
  overload over what it uses of the window (the editor extensions, the format and completion sources, the project
  folder), so that a module test records them (a window's `CodeIntelligence` cannot be built outside
  editor-intelligence); one handle ends both sources and the image threads.
- **Insert Table popup** (`InsertTablePopup`): a plain `Popup` with a 10 × 10 grid of squares, the size label
  ("3 × 2", columns × body rows, starting there) and a hint. It takes the focus like the rename field
  ([ADR 0149](0149-rename-file-structure-go-to-symbol.md)): JavaFX gives the owner window's keys to the popup's focus
  owner, the grid, first, and the content consumes every key, so none reaches the editor. Arrows and the pointer pick
  the size (`TableSize`, FX-free), Enter or a click inserts `newTable` at the caret, Escape, a press outside (auto-hide)
  and the window moving, minimizing or losing the focus close it; on every close the text area is asked for the focus.
  Below the Table button, or at the caret when opened from the menu (anchored at the text area; inside the area's
  top left corner when the caret has no bounds on screen); above when there is no room below. Not opened while the
  editor cannot be edited. Rejected: a `CaretPopup` or `EditorPopupWindow`, which strip focus traversal and leave the
  keys to the editor's bindings, where an arrow would also move the caret. Its
  stylesheet (`insert-table.css`, on the popup's content) uses looked-up colours only: a fill a little brighter than
  the panes (`derive(-fx-background, 8%)`, so that it stands out from the text in dark, as the caret popups do), the
  picked squares the accent. Its paint test sets theme.css's dark tints on the popup's root, as the tests' scenes have
  no theme.css.

## Preview: drop and double-click
- `PreviewFileView` overrides `fileDrop` with a target (`PreviewFileDrop`) that forwards `dragOver` and `drop` to
  the embedded editor's target, which takes drops only over the visible text (so not over the preview side or in
  Preview mode); over the open table of contents, which floats over the source, it answers `false` and sends
  `dragExit` to the source, which hides its caret.
- `Preview.jumpsToSource` (default `false`; the Markdown preview `true`): a primary double-click (the JavaFX event,
  not a DOM one; not on a link) asks the page for `sluide.sourceAt(x, y)` in CSS pixels (the point divided by the web
  view's zoom): the source offset (`data-o` run plus the index in it, ADR 0166's `offsetAt`) and the `data-line` of
  the block. The offset is used only while the source is not dirty, since the page shows the saved text; else, or
  without a run, the start of the line; both clamped. The jump is `showPosition`: Preview turns into Split, and the
  source takes the focus.

## Explorer drag into editors
- The explorer keeps its own mouse drag ([ADR 0073](0073-explorer-multi-selection-and-moving.md)): the platform's drag
  and drop left a stale pointer grab on Linux, so it is not used to reach the editors either. Instead the tree hands
  the part of the drag outside its bounds to `ide`: `FileExplorerView.dragOutside: ExplorerDragOutside?` with `over`,
  `exit` and `drop`, in screen coordinates, with the dragged entries' outermost paths (absolute, normalized: the
  ones a move would take).
- Outside the tree (`TreeDragAndDrop`, `OutsideDrag`) there is no folder target and no autoscroll; the drag image keeps
  following the pointer. `exit` is called once when the pointer comes back into the tree, and on Escape, cancel and
  focus loss if `over` was called since the last `exit`. A release outside ends the drag at once like a release
  without a target (the selection is restored, nothing is moved or copied, the click after it is swallowed) and calls
  `drop` after the release, like the tree's own drop, since the target may ask in a dialog. A release inside after
  moving outside calls `exit`. The copy modifier does not matter outside.
- `ide` (`WindowExplorer`, `ExplorerEditorDrop`; not `MainWindow`) routes to exactly one target: the first shown view
  of the editor area (the selected tab of either side, `EditorArea.shownViews()`, a diff instead of its editor) whose
  node contains the point (inside the clip of every ancestor: a side of the split area cuts off a view wider than
  itself, which must not take points over the other side) and whose `FileView.fileDrop` is non-null. A change of
  target sends `dragExit` to the old one first; a drop goes to the target under the point only. Only the main
  window's explorer is routed; the drag never goes to other windows.
- No editor takes the drag where a window lies above the main window over the point: JavaFX has no stacking order, but
  during a drag the tree has the focus, so the main window is in front, and only windows it owns (dialogs, popups; the
  explorer's drag image is excluded) and always-on-top stages can lie above it, unless minimized. Another project's
  window or the review window (unowned) does not count, as it may lie behind or be minimized. JavaFX cannot see the
  windows of other applications, so one of those over the editor does not stop the drag: a known limit.
- Drops from the operating system stay out of scope: they would need the platform's drag and drop.

## Checks and word count
- **AST based:** `MarkdownLinkDiagnostics` and `MarkdownWordCounter` (what a word is: `WordRules`, ADR 0211, in `text-editing` since ADR 0213) walk the commonmark tree of `MarkdownRenderer.parse` (with
  inline source spans), so code, code spans, HTML and front matter are skipped by construction and no regex runs over
  raw markup. The walk is iterative (`walk`), because quotes nested ten thousands deep must not overflow the stack.
- **Destination span:** commonmark gives the span of the whole link, so the destination is found after the label's end
  (the end of its last child) with a small scanner that follows CommonMark's rules (`<…>`, balanced parentheses,
  escapes); a reference link has no `](` there and is skipped, its definition is checked instead.
- **Slugs:** the heading ids come from the preview's own `HeadingAnchorExtension` rendering each heading, as a flat
  copy with just its texts and code (all the id depends on), in document order, so duplicates agree with the preview.
  HTML anchors are read with jsoup.
- **Files:** `file:` URIs are absolute paths of the file system, a leading `/` is the project root (as on GitHub); both
  are decisions of this round, the preview resolves `/x` as a file system path. The check decodes escapes like the
  preview (`URI(path).path`, `decodedLinkPath`), one decoder for check and completion; a destination that does not
  parse (a lone `%`) "cannot be resolved". Same-page fragments are decoded as the preview's `decodeURIComponent` does.
  `other.md#anchor` reads that file wherever it lies (also outside the project, through an absolute `file:` URI or
  `../..`), only if it is a regular file (a named pipe would block the check for ever), up to 1 MiB.
- **Threads:** the diagnostics source runs where the intelligence runs sources (off the FX thread), the word count on the
  status line's counting thread (amended by 0213: it was a named single thread of its own, debounced 300 ms), both read
  the text as a snapshot. Neither is a background task row: they are frequent reads the user did not start
  (`ui-conventions.md`).
- **Known limit:** commonmark-java 0.30 places the source spans of inlines in a table cell one character early after
  each `\|`. Both the link check (the destination is not found) and the word count (the link counts as an autolink)
  miss a link after an escaped pipe in a cell. Decided not to work around it; `MarkdownLinkDiagnosticsTest` and
  `MarkdownWordCounterTest` pin both outcomes, so a commonmark upgrade that fixes the spans shows up as a failing test.
## Images, paste and completion
Added with the image, paste and link completion package; code in `markdown-editor`, packages `editing.images` and
`editing.links`.
- **Seams:** `ImageSupport` is built per window by `MarkdownEditingContribution` over four seams, so that tests never show a
  dialog or touch the system clipboard (ADR 0084): `ImageDialogs` (the paste dialog, the file chooser, the error alert;
  the real ones are `FxImageDialogs`), `ImageClipboard`, `Background` (a `BackgroundTasks` task on a `NamedThreads`
  executor, result on the FX thread, ADR 0060, 0061) and the chooser (`showSourceChooser`). A second small extension
  (`ImageEditorExtension`) adds the paste and drop handlers, because the editing extension's parts have no paste hook;
  Insert Image and Paste Image… come through `insertImage` and `insertItems`. Results of work still running when the
  editor's handle closes, or arriving while the editor cannot be edited, are dropped, except a saved image, which is
  announced with its path.
- **Storage:** the last folder of a pasted image is `markdownEditing.imageFolder` in the project's data, relative to the
  project with `/` (one top-level field per module, ADR 0090). A stored value that leaves the project or is no text is
  ignored; a folder outside the project is not remembered.
- **Scan limits:** names only, no file contents; no symbolic links (a link could lead out of the project or loop);
  dot folders and build output are skipped because they hold thousands of generated images; 10,000 files bound the
  memory and the chooser's filtering. Sorted by distance from the Markdown file, because the images of a document are
  usually near it.
- **Paste rule:** the image is taken only when the clipboard has no text, so that copying from an application that
  offers both still pastes the text; Insert ▸ Paste Image… overrides. The name is validated in the dialog (plain file
  name, taken names refused) and the write uses `CREATE_NEW`, so the safety rule of never overwriting holds against races
  too (`docs/safety.md`, "Files").
- **Drop links:** `linkText`'s path form (now `MarkdownLinkSyntax`, ADR 0211); folders get a trailing `/` through a
  small wrapper (`linkText` stays file-only), images are recognised by extension, several files go one per line.
- **Completion context:** decided over the line text (see `linkContext`): the last `](` before the caret, a destination
  not yet closed, outside inline code spans and fenced code. Items filter by the fixed part of the typed name as the
  popup requires; names that need the `<…>` form are offered only inside it.
- **Slug source:** the anchors come from `MarkdownRenderer.headingIds`, the one id rule the check uses too (flat heading
  copies rendered with the preview's own extension list), so duplicates and special characters match the preview; the
  test compares with the real renderer's output. Another file's headings are read by one reader (regular files only,
  1 MiB, UTF-8).
- **Scan first, then the chooser:** Insert Image… scans before it opens the chooser, which differs from showing the
  popup at once and filling it: `showSourceChooser` takes a fixed list, so the rows and the "First 10,000 images" note
  must be known first. A second Insert Image… while a scan for that editor runs does nothing, and the walk ends when the
  scan is cancelled or the editor closes. A project folder that is itself a symbolic link is walked at its real path
  (the walk does not follow links, not even its start) and the hits are mapped back under the folder as given.
- **Names the preview cannot resolve as written:** the preview resolves a link or image destination through a URI: a `#`
  or `?` starts a fragment or query that is dropped, `%` starts an escape, a lone `%` does not parse, and characters
  such as `[ ] { } | ^` are refused. So for every file (chooser, Browse…, pasted images, drops, completion) the path
  is escaped once (`escapedPath`): every character the URI path refuses is percent-encoded as UTF-8 (plain spaces and
  parentheses keep the `<…>` form), and a relative path whose first segment holds a `:` gets `./`, so it is no scheme.
  The URI decodes them for links and images alike (`LinkEncodingTest` renders both); the paste dialog accepts such
  names.
- **Saves apart:** pasted images are written on their own executor, so that a scan never delays a paste; a saved image
  whose editor closed or became read-only meanwhile is announced with its path instead of inserted.

## Consequences
- A feature can select after its edits, take Enter or Tab without stealing them from popups, paste non-text content and
  take dropped files, in any code editor, without a module edge.
- An extension's `addEventFilter` filter can no longer consume a key press before a key binding; only a filter of a
  parent can.
- Views declared `EditableFileView by editor` over a `CodeEditor` get its `fileDrop` by delegation; only views that do
  not delegate (`PreviewFileView`) forward it themselves, which the previews do with their Markdown part.
- Drops from the operating system stay out of scope ([ideas](../ideas/markdown-editing-later.md)).
- Listed in [../index.md](../index.md).
