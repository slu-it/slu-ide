# 0206. Markdown editing helpers

- Status: accepted; amends [0108](0108-code-editor-extensions-and-context-menu.md), [0141](0141-editor-api-for-language-features.md), [0145](0145-code-intelligence-module.md); see [0128](0128-read-aloud-in-editors.md)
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
The editor-core part (this package); the Markdown parts follow in later amendments of this record.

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
  keys are `first` (`CaretPopup`, the hover's and the completion's Escape), so an open completion keeps Enter, Tab and
  Escape whatever attached first. The filter comes before the filters of `addEventFilter`; before, a binding and such a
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
  the editor's text area when opened from the menu.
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
- **Toolbar:** each subgroup is an `HBox` with `markdown-editing.css` on it (the toolbar is another module's); the
  buttons are icon-only, never take the focus and have tooltips with the key.

## Consequences
- A feature can select after its edits, take Enter or Tab without stealing them from popups, paste non-text content and
  take dropped files, in any code editor, without a module edge.
- An extension's `addEventFilter` filter can no longer consume a key press before a key binding; only a filter of a
  parent can.
- Views declared `EditableFileView by editor` over a `CodeEditor` get its `fileDrop` by delegation; only views that do
  not delegate (`PreviewFileView`) forward it themselves, which the previews do with their Markdown part.
- Not done here: the explorer side of the drag and the routing in `ide` (a later part of this round), drops from the
  operating system.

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

- Listed in [../index.md](../index.md).
