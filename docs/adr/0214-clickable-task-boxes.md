# 0214. Clickable task boxes in previews

- Status: accepted (the base in `editor-preview` and `editor-core`; Markdown and AsciiDoc built); amends
  [0017](0017-webview-previews.md) and [0209](0209-live-preview.md); see [0016](0016-markdown-preview.md),
  [0166](0166-read-aloud-highlight-in-markdown-preview.md)
- Date: 2026-12-11

## Context
The user asked: "For checkbox lists, I would like to be able to click the checkbox in the preview to switch the state
in the source." Previews render task items (`- [ ] item`) as disabled checkboxes; the page knows the source line of
each block (`data-line`, the scroll sync and the double-click jump use it), but not where a box's character is, and a
page can be out of date: with live preview off it shows the saved text, with it on it catches up after a pause in
typing (ADR 0209).

## Decision
- **Hook:** `Preview.taskBox(text, line): TaskBox?` (default null: the boxes are not clickable) says, on the parsed
  source, whether a task item starts on `line` of `text` and where its box is: `TaskBox(start, end, checked)`, `start`
  the `[`, `end` after the `]`. The format decides, not a regex over the page or the text. `line` comes from the page
  and may lie beyond the text (raw HTML can carry any `data-line`): the answer is null then, never an exception. A
  format sets both `taskBox` and `Preview.togglesTasks`: the flag turns the clicks on (without it the page is not even
  asked, so the user's own pages that define `window.sluide` decide nothing) and gives the boxes a pointer (below).
  Its boxes are `disabled` inputs (below).
- **Page contract** (`preview.js`, every page with our script): `sluide.taskBoxAt(x, y)` (CSS pixels of the viewport)
  gives the `data-line` of the own list item of a task box under the point (a `disabled`
  `li input[type=checkbox]` that is the first content of its item or of the item's first paragraph), else -1 (also for
  a line that is no non-negative number). `sluide.sourceAt` knows nothing on such a box, as on a link, so the
  double-click jump ignores boxes.
- **Click** (`PreviewTaskToggle`, beside `DoubleClickJump`, created in `PreviewFileViewWiring`, living as long as the
  view): on a preview that `togglesTasks`, a plain click of any click count on a box (the JavaFX `MouseEvent` at the
  web view, its point divided by `webView.zoom`) flips the box: a quick double-click flips it twice, like a checkbox.
  Plain: the primary button, no modifier held (Shift, Control, Alt, Meta), the pointer not moved since the press
  (`isStillSincePress`: a drag released over a box is no click) and the press no popup trigger (the context-menu
  gesture, macOS Ctrl+click, remembered from the press). Anything else is left alone and goes on. The press of such a
  click on a box (primary button, no modifier, no popup trigger: `isPlainPress`; whether the pointer moves is known
  only at the click, as a press is "still since press" only as the second of a double-click) is consumed in a filter
  too (amended 2026-12-11, found in the real app): the WebView hands every
  press to WebKit, whose page then asks for the focus (`WebPageClientImpl.setFocus` → `WebView.requestFocus`), so a
  click on a box took the keyboard focus from the source and Undo went to the page. The scene still makes the click
  of a consumed press and release (`Scene.ClickGenerator` runs whether the press was consumed or not;
  `PreviewTaskToggleUiTest` drives a press and release through the scene). Any other press (text, links, the context
  menu, other buttons, previews that do not toggle tasks) reaches WebKit as before and focuses the page. The click on
  a box is consumed, which keeps the other JavaFX handlers off it. WebKit still gets the release, a mouseup without its
  mousedown, which clicks nothing; the boxes must be `disabled` inputs all the same, so that the page never flips a box
  itself. The decision is the FX-free `taskToggleEdit`: nothing unless the page is current; the preview's
  box is checked against the text (in range, `[`, one character, `]`) before the edit. The flip replaces the one
  character inside the brackets: a checked box's with a space, any other with `x`. A source that cannot be edited
  (read-only, locked) refuses the edit (`applyEditsInPlace` returns false), and then nothing else happens.
- **Strict:** a click toggles only while the page shows the editor's text (`PreviewFileView.pageIsCurrent()`): only then
  are the page's lines the source's. With live preview off and unsaved edits, or while the page has not caught up
  with typing, the click does nothing. The second click of a quick double-click toggles only if the page caught up in
  between (a small page does within the click interval; a large one may not).
- **Like typing:** the edit goes into the source as one undo step, unsaved, never saved
  (`CodeEditor.applyEditsInPlace`, new in `editor-core`: `ExtensibleCodeEditor.applyEdits` without keeping the caret in
  view). Nothing else moves: the mode stays (Preview stays Preview), as do focus, caret, selection and the source's
  scroll position, also with the caret out of view (`applyEdits` would scroll to it). The edit has the length of what
  it replaces, so caret and selection keep their offsets.
- **Immediate update:** after a flip the view asks `LiveUpdates.changed()`, so a view that follows the text (live
  preview on, within the budget, not save-only) updates at once instead of after the debounce (at least 1 s); the
  debounce the edit started then finds the text shown already. The page's box is never flipped by script: it changes
  only with the rebuilt page.
- **Look:** boxes keep their look (disabled inputs). On the pages of a preview that `togglesTasks`, the view sets the
  body class `task-boxes` once a page of its own has loaded (pages with our script only); `preview.css` gives
  a pointer to what CSS can say of a task box (`li[data-line] > input[type=checkbox][disabled]:first-child`, the same
  in the item's first `p`); `:first-child` does not see text, so a box after text in its item also gets one. Updates
  in place keep the body's classes. Exports carry no class, so their boxes keep the default cursor. The frame order
  of ADR 0203 is unchanged.
- No key binding, menu item, setting or persistence.

### Formats
- **Markdown** (`markdown-editor`, built): `markdownTaskBox` walks the parsed commonmark document for the list item that
  starts on the line and has a `TaskListItemMarker`; its first paragraph's source span gives the brackets.
- **AsciiDoc** (`asciidoc-editor`, built): `AsciidocTaskBoxes.show` replaces the markers Asciidoctor writes in
  `ul.checklist` items (glyphs, font icons, `%interactive` inputs) by `disabled` checkboxes, in the preview's page only
  (the export keeps the glyphs); `taskBox` parses the item's line with the editing helpers' list-line parser (ADR 0212).
  A box shows only on an item whose own line has a box (`[ ]`, `[x]`, `[*]` and a space), so items from an `include::`
  (their line is the include line) and bullets the parser does not know (`•`, six stars) keep Asciidoctor's glyphs; in
  an `%interactive` list they keep a disabled box that does nothing.

### Out of scope
Notebook Markdown cells (the source is the `.ipynb` JSON), HTML previews (the user's own page), MDX and exports. Ideas
for later: [preview-task-boxes-later.md](../ideas/preview-task-boxes-later.md).

## Consequences
- A format gets clickable boxes by implementing `taskBox`, setting `togglesTasks` and rendering its boxes `disabled`;
  the click, the strictness, the update and the look are the base's.
- With live preview off, a box can be clicked once until the file is saved: the edit makes the page stale.
- Every plain press and every plain click on the page of a preview that `togglesTasks` asks the page once
  (`sluide.taskBoxAt`); other previews' pages are not asked. `sluide.sourceAt` knows nothing on a box on every page.
- `CodeEditor` has a new member, `applyEditsInPlace`, for edits an embedding view makes from outside the source.
- Tests: `PreviewTaskToggleTest` (the decision), `PreviewTaskToggleUiTest` (page contract, clicks, update, pointer;
  `FakeLivePreview.taskBoxOf` gives the boxes), `CodeEditorUiTest` (the edit in place), in
  `markdown-editor` `TaskBoxesTest` (`markdownTaskBox`) and `MarkdownFileViewUiTest` (click and look), and in
  `asciidoc-editor` `AsciidocTaskBoxesTest` (the markers and `taskBox`), `AsciidocPreviewUiTest` (click and look).
- Listed in [../index.md](../index.md).
