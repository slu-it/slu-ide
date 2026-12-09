# 0197. Key paths at the caret

- Status: accepted; amends [0196](0196-in-process-diagnostics-sources.md) (its runner's scheduling moved into a
  generic source runner, `AttachedDiagnostics` became `AttachedSource`) and [0145](0145-code-intelligence-module.md)
  (a third kind of in-process source) and [0141](0141-editor-api-for-language-features.md) (the editor API
  `addPreviewMenuItems`), [0146](0146-navigation.md) (the Navigate item Go to JSON/YAML Path…),
  [0064](0064-json-preview.md) and [0079](0079-yaml-preview.md) (the previews' `data-offset` and right-click menu);
  amended by [0198](0198-format-sources.md) (a source closed with its editor gives the menu no items) and
  [0209](0209-live-preview.md) (a live preview's menu also shows where the page has no node); see
  [0084](0084-testability-logic-out-of-controls.md)
- Date: 2026-11-28

## Context
People need the path of a value in JSON and YAML all the time (jq, yq, kubectl, Helm, Spring) and read it off the
indentation by hand. Round 2 of the JSON/YAML editing work shows the path at the caret, copies it in several notations
and jumps to a typed path. As with round 1's checks ([ADR 0196](0196-in-process-diagnostics-sources.md)), the formats
stay out of `code-intelligence`: it needs a seam for "the path of the node at an offset" from a module that knows the
format, built in the background like the checks, and shown without a language server.

## Decision
- **API** (root package, `KeyPathSource.kt`): `fun interface KeyPathSource` with
  `index(file, text, cancelled): KeyPathLookup?`, called off the FX thread on a snapshot, returning early once
  `cancelled()` is true. `KeyPathLookup` is the immutable index of that text, asked on the FX thread and fast:
  `at(offset): KeyPathPlace?` (the innermost node, ends included; `null` where none is) and
  `find(query, near): KeyPathTarget` (`Found(offset)` or `NotFound(message)`). `KeyPathPlace(prefix, crumbs, copies,
  tooltip)`: an optional prefix (`doc 2`, `line 3`), the `KeyPathCrumb(label, offset)`s from the outermost, the
  `KeyPathCopy(label, text, disabledReason)`s (the first is the default) and the status item's tooltip. Every offset is
  a whole-document UTF-16 offset into the indexed text. Labels, prefixes and copy texts are the source's business:
  `code-intelligence` shows them as given.
- **Registration:** `CodeIntelligence.addKeyPathSource(appliesTo, name, source): AutoCloseable` (FX thread; `name` is
  `JSON` or `YAML`, which names the menu items `Copy JSON Path` / `Copy YAML Path` and the Go to field). The list
  lives in `KeyPathSources`; like a diagnostics source, the first
  registered that applies is attached to an editor no language server serves, live on add and close, detached by a
  rename to a served file or one no source applies to, and told of a rename it stays for (`fileChanged`: the version is
  raised and it indexes again). `EditorAttachment` follows both kinds through one private `FollowedSource`, and both
  handles are an `AttachedSource` (`fileChanged`, `menuItems`, `close`; it replaces `AttachedDiagnostics`); the
  editor's one context menu provider shows the key path handle's items after the quick fixes (the Copy submenu and
  the Go to item, below).
- **Runner** (`binding/SourceRunner<T>`, amends ADR 0196): the scheduling of `SourceDiagnosticsRunner` moved out
  unchanged: a run at once on attach, then `sourceDelay(length) = max(300 ms, 200 ms per MiB)` after the last change,
  one run at a time (a change cancels it; the next starts when the delay has passed and the one out has ended), a
  version counter that drops results for another text, `fileChanged`, the injected executor, dispatch and schedule, a
  failure logged with the source's label and the exception's class only and counted as a `null` result. It keeps
  `result`, `resultVersion`, `version` and `fresh` (`resultVersion == version`), tells `changed` after each raise of the
  version and `arrived` with each result. `runNow(then)` is for the features that act on a stale index: `then(result)`
  at once while fresh; else when the run for the current text ends, started now unless one for it is out (a run out for
  an older text ends first, never beside it); `then(null)` when the text changes or the file is renamed before that (at
  the change) or the run fails; nothing after `close`. `SourceDiagnosticsRunner` keeps placing, showing and following
  its diagnostics and the fixes; its placing moved into the run, off the FX thread.
- **Per editor** (`keypath/KeyPathEditor`, FX-free): the runner over the source, and what the status item shows
  (`KeyPathShown(place, stale)`): on each result the place at the caret; on each caret move (`caretOffsetProperty`)
  the place at the new caret, read through `dispatch` once the event that moved it is done, because the editor may
  tell a caret move before the change of the text it came with, when the index still looks fresh. While a newer text
  waits for its index (`fresh` false) the last place stays, `stale`, and caret moves change nothing.
- **Status item** (`keypath/KeyPathStatusItem`, behind the small `KeyPathStatus` interface so that tests without a
  scene can leave it out): one `HBox` in `editor.addStatusItem` from the attach to the detach, its labels replaced as
  the place changes: `prefix ›` when there is one, then the crumbs separated by `›`. More than eight
  crumbs show the first, `…` and the last six (`shownCrumbs`); the `…` and the whole item get the place's tooltip. A
  left-click on a crumb moves the caret with `jumpTo` (as the other navigation jumps) and records the jump in the
  window's `NavigationHistory`, which takes any two `SourcePosition`s, so Back returns (through the host, as the editor
  is no binding); the labels are not focus traversable, so the focus stays in the text. A right-click on the item calls
  `KeyPathEditor.onStatusMenu` (screen point), which the copy feature sets to its menu. Stale: style class `stale` (the
  item at 0.5 opacity) and crumbs that do not jump. A place of `null` (and the time before the first index) shows an
  empty label as high as a crumb, so the bar stays and the text area never changes height when the caret moves to
  blank text or the text turns invalid. Its stylesheet `key-path-status.css` is on the node (status
  items do not get the editor's stylesheets), system font, looked-up colours and opacities only, so no dark rules.
- **Hooks the features use** (internal): `KeyPathEditors.of(editor): KeyPathEditor?` (removed when the handle
  closes, like `EditorDiagnostics`), with `name`, `runner` (`result`, `fresh`, `runNow`), `placeAt(offset)` (the fresh
  index's place, `null` while stale), `jump(crumb)` and `onStatusMenu`; `AttachedSource.menuItems()` of the key path
  handle for the context menu; the keys `COPY_KEY_PATH_KEYS` (Shortcut+Alt+Shift+C) and `GO_TO_KEY_PATH_KEYS`
  (Shortcut+Alt+Shift+G) declared beside the other key constants, bound by the copy and Go to features.
- **Copy** (`keypath/KeyPathActions`, with the decisions as data in `KeyPathCopyModel`): the context menu has a
  submenu `Copy JSON Path` / `Copy YAML Path` (named after the source) with one item per `KeyPathPlace.copies` entry of
  the place at the caret, `<label>   <text>`, disabled with ` (<reason>)` appended when the copy has a reason; the first
  item shows `COPY_KEY_PATH_KEYS`. A stale index or no place gives one disabled item, `(checking…)` or
  `(no value at the caret)`. Copying puts the text on the clipboard (a constructor seam of `KeyPathFeature`, a fake in
  tests) and shows the `CaretNote` "Copied <text>" at the caret. Shortcut+Alt+Shift+C is an editor key binding, consumed
  whenever a source is attached, and copies the first copy: no place says "No value at the caret", a disabled first copy
  its reason capitalised ("At the root"). The stale rule: with a stale index the key and the status item's right-click
  menu (a `ContextMenu` with the same copy items at the screen point, shown through a seam of `KeyPathActions`) run
  the index at once (`runNow`) and act on arrival for the caret as of the key press or the click (read before the run
  starts); a text that changed meanwhile, or a failed run, says "The text changed. Try again." The context menu's
  submenu does not wait: it shows `(checking…)`.
- **Go to** (`keypath/KeyPathGoTo`, FX-free over the small `GoToView`; `GoToKeyPathField` is the view): a field popup
  built like `RenameField` at the top centre of the editor's text (`editorAnchor`, `searchPopupPosition`), titled "Go
  to JSON Path" / "Go to YAML Path", prompt `.spec.containers[0].image, $.a, /a/0, a.b`, with a problem line below. It
  takes the focus and its keys, Escape, a click outside, a lost focus or a moved window close it and the text area
  gets the focus back; it is a caret overlay, so it replaces a hover, a quick-fix list or a note and they replace it.
  Enter (an empty query does nothing): a stale index runs first; then `find(query, near = caret)`: `Found` closes the
  field and moves the caret as a crumb's jump does (`KeyPathEditor.moveTo`: recorded in the window's Back/Forward
  history, the focus left alone, the line scrolled into view); `NotFound` shows its message under the field, which
  stays. An answer is ignored when the field was closed meanwhile, or opened again, or another query was sent since.
  Opened by Shortcut+Alt+Shift+G (editor key binding), the context menu item `Go to JSON Path…` (accelerator shown
  only) and `CodeIntelligence.goToKeyPath()` for Navigate → "Go to JSON/YAML Path…", which acts on the focused editor
  among those its own window's `KeyPathFeature` attached (`KeyPathNavigations`, one per window like
  `ProblemNavigations`, so another window's editor, whose focus owner survives the window's deactivation, is never
  found) and is disabled while none is focused (`goToKeyPathBlocker()`: "no editor with key paths focused").
  Opened by its key binding, the field drops the characters typed while the chord is still held (Linux delivers
  Ctrl+Alt+Shift+G's character after the focus moved into the field) until a key is released or pressed, the rule of the
  encrypted tab after a lock by a key (ADR 0162); the copy chord's character is consumed by the editor binding.
- **Preview menu** (`keypath/PreviewKeyPathMenu`): the editor hook `ExtensibleCodeEditor.addPreviewMenuItems(items:
  (offset: Int) -> List<MenuItem>): AutoCloseable` (file-viewers, default no-op; the code view keeps the providers,
  removable by the handle) with the public accessor `CodeEditor.previewMenuItems(offset)` that a preview asks. The
  JSON and YAML renderers put `data-offset` on every node element: the UTF-16 offset in the saved text of a member's
  key, else of the value (a block sequence item: its `-`, found by the sequence's dash column on the nearest line at
  or above the value's whose character there is a `-` with only spaces or parents' `- ` before it, so never in a
  comment or a flow sequence, with a span of its own around a compact item's first key that carries the key's offset,
  so a right-click on the key gives the member and one on the dash or the row's blank part the item; the continuation
  lines of a multi-line scalar carry their node's), so minified JSON and flow YAML need no line guessing. The
  right-click is handled on the JavaFX side: a WebView whose own menu is disabled gets no `contextmenu` event in the
  page (found in the real app; the first version listened in the page and only a synthetic DOM event reached it).
  `PreviewContextMenu` handles `ContextMenuEvent.CONTEXT_MENU_REQUESTED` (the platform's popup trigger), asks the page
  for the node under the point (`sluide.nodeOffsetAt(x, y)`: `elementFromPoint` and its nearest `[data-offset]`, `-1`
  for none; the point is the pointer's place in the view divided by the page zoom) and shows a JavaFX `ContextMenu` at
  the pointer when the source answers items; no node, no menu (for a preview with a Live Preview item the menu shows
  without a node too, ADR 0209). `KeyPathFeature.attach` attaches the provider to the
  editor, with the feature's clipboard seam for a choice, and closes it with the attachment. The provider asks
  `placeAt(offset)`; while the editor is dirty the submenu `Copy JSON Path` holds one disabled note `(save first: the
  preview shows the saved file)`, as the offsets are into the saved text; a stale index gives `(checking…)`; no place,
  no items. The items are the copy menu's `copyChoices`.
  Amended by ADR 0209: the hook is `addPreviewMenuItems(items: (offset: Int, current: Boolean) -> ...)` and
  `previewMenuItems(offset, current)`: the offset is one of the page's text, `current` says that text is the editor's.
  The note, now `(the preview does not show the current text)`, shows while the page is not current, not while the
  editor is dirty: with the page caught up by the live preview the items work on an unsaved editor.
- **JSON and YAML** (`json-yaml/KeyPaths`, mapping in `ide/.../codeintelligence/JsonYamlKeyPaths.kt`, registered in
  `CodeIntelligenceWiring`): the index and notations are json-yaml's; `ide` only maps. Prefix `doc N` for YAML with
  several documents, `line N` for JSON Lines (dialect from the path at each run); crumbs `root`, names (escaped, cut at
  40 with `…`), `[n]`, `?` and `*name` as given; copies `jq / yq`, `JSONPath`, `JSON Pointer`, `Dotted`, all disabled
  with "at the root" or "a key that is not a string", only Dotted with "not expressible in this notation"; the tooltip
  is the jq path. See [json-yaml-paths.md](../features/json-yaml-paths.md).

Rejected:
- **Re-adding the status item on each caret move:** it would flicker and change places with other items; the node
  stays and its labels change.
- **Taking the item out of the bar where no node is:** the bar would hide and the text area grow by a line each time
  the caret moves onto blank text, and shrink again.
- **Asking the index in the caret listener at once:** with the caret told before the change, the old index would answer
  for an offset in the new text, and that wrong place would stay, dimmed, until the next index.

## Consequences
- A module can show the path at the caret in editors without a language server, and `code-intelligence` knows nothing
  of JSON or YAML; the diagnostics and key path sources share one scheduler.
- The path follows the caret a pulse later, and on a big file after an edit it shows dimmed until the index is back
  (2 s after the last change at 10 MiB).
- Back after a crumb's jump in a source editor opens the place through the host, and starts from where the last jump
  arrived, not from the live caret (the history knows the carets of bound editors only).
- Two sources per JSON or YAML editor (diagnostics and key paths) each copy `editor.text` once per run, after a pause.
  The JSON index keeps its text snapshot for decoding keys lazily, so an open JSON editor holds about its text's size
  more.
- Listed in [../index.md](../index.md).
