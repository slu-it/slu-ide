# 0197. Key paths at the caret

- Status: accepted; amends [0196](0196-in-process-diagnostics-sources.md) (its runner's scheduling moved into a
  generic source runner, `AttachedDiagnostics` became `AttachedSource`) and [0145](0145-code-intelligence-module.md)
  (a third kind of in-process source); see [0146](0146-navigation.md),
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
  `JSON` or `YAML`, for the later menu items). The list lives in `KeyPathSources`; like a diagnostics source, the first
  registered that applies is attached to an editor no language server serves, live on add and close, detached by a
  rename to a served file or one no source applies to, and told of a rename it stays for (`fileChanged`: the version is
  raised and it indexes again). `EditorAttachment` follows both kinds through one private `FollowedSource`, and both
  handles are an `AttachedSource` (`fileChanged`, `menuItems`, `close`; it replaces `AttachedDiagnostics`); the
  editor's one context menu provider shows the key path handle's items after the quick fixes (none yet).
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
  `KeyPathEditor.onStatusMenu` (screen point), unset until the copy feature sets it. Stale: style class `stale` (the
  item at 0.5 opacity) and crumbs that do not jump. A place of `null` (and the time before the first index) shows an
  empty label as high as a crumb, so the bar stays and the text area never changes height when the caret moves to
  blank text or the text turns invalid. Its stylesheet `key-path-status.css` is on the node (status
  items do not get the editor's stylesheets), system font, looked-up colours and opacities only, so no dark rules.
- **Hooks for the later packages** (internal): `KeyPathEditors.of(editor): KeyPathEditor?` (removed when the handle
  closes, like `EditorDiagnostics`), with `name`, `runner` (`result`, `fresh`, `runNow`), `placeAt(offset)` (the fresh
  index's place, `null` while stale), `jump(crumb)` and `onStatusMenu`; `AttachedSource.menuItems()` of the key path
  handle for the context menu; the keys `COPY_KEY_PATH_KEYS` (Shortcut+Alt+Shift+C) and `GO_TO_KEY_PATH_KEYS`
  (Shortcut+Alt+Shift+G) declared beside the other key constants, bound by the copy and Go to package.
- **Later in round 2:** the JSON and YAML index (`json-yaml`), Copy Path, Shortcut+Alt+Shift+C, Go to Path, the status
  right-click menu and the Navigate item, the preview's copy menu, and the wiring in `ide` come in their own packages;
  they amend this ADR where they decide more.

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
- Listed in [../index.md](../index.md).
