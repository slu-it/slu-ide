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

## Consequences
- A feature can select after its edits, take Enter or Tab without stealing them from popups, paste non-text content and
  take dropped files, in any code editor, without a module edge.
- An extension's `addEventFilter` filter can no longer consume a key press before a key binding; only a filter of a
  parent can.
- Views declared `EditableFileView by editor` over a `CodeEditor` get its `fileDrop` by delegation; only views that do
  not delegate (`PreviewFileView`) forward it themselves, which the previews do with their Markdown part.
- Not done here: the explorer side of the drag and the routing in `ide` (a later part of this round), drops from the
  operating system.
- Listed in [../index.md](../index.md).
