# 0145. Code intelligence in the editors: module `code-intelligence`, bindings, banners and popups

- Status: accepted; amended by [0146](0146-navigation.md) (`popupOwner` for focus), [0147](0147-completion-signature-help-and-docs.md)
  (`CaretPopup` Tab callback, popups above their anchor), [0148](0148-diagnostics-quick-fixes-semantic-highlighting.md)
  (`CaretPopup` `choosable`, `DocumentBinding.bindingOf`), [0149](0149-rename-file-structure-go-to-symbol.md)
  (`PopupCell.indent`, the search popup that takes the focus, `DocumentBinding.bindings`),
  [0151](0151-workspace-folders-per-project.md) (status line, environment notice),
  [0184](0184-preview-of-places-in-caret-lists.md) (`CaretPopup` footer and `onSelected`),
  [0196](0196-in-process-diagnostics-sources.md) (diagnostics sources beside the completion sources, the hover popup
  without a binding), [0197](0197-key-paths-at-the-caret.md) (key path sources, a third kind of in-process source),
  [0198](0198-format-sources.md) (format sources, a fourth kind of in-process source), [0201](0201-in-process-symbol-sources.md) (symbol sources),
  [0206](0206-markdown-editing-helpers.md) (popup keys are `first` key bindings),
  [0213](0213-status-line-of-text-editors.md) (the status line's zones replace `keepLast`), and below (completion sources, 2026-11-21; trigger characters per source and filtering after a
  fixed part, 2026-11-28; hover and status sources, their banner and `refreshSources`, 2026-11-29); amends
  [0142](0142-language-server-foundation.md) (`ServerInstaller.toolName`, `ServerAvailability.Failed.canRetry`),
  [0141](0141-editor-api-for-language-features.md) (`popupOwner`),
  [0108](0108-code-editor-extensions-and-context-menu.md) (`CodeEditorExtensions.extensions` public),
  [0196](0196-in-process-diagnostics-sources.md) (2026-11-29: the source hover popup shared with a hover source,
  `refreshSources`); see
  [0141](0141-editor-api-for-language-features.md), [0144](0144-python-via-ty.md),
  [0108](0108-code-editor-extensions-and-context-menu.md), [0070](0070-window-services.md),
  [0101](0101-shared-data-file.md), [0084](0084-testability-logic-out-of-controls.md),
  [0054](0054-keep-source-files-small.md); amended by [0203](0203-editor-modules-per-file-type.md)
- Date: 2026-11-08

## Context
The language-server client ([ADR 0142](0142-language-server-foundation.md)) and the editor API for language features
([ADR 0141](0141-editor-api-for-language-features.md)) are in place, and Python has its server spec and installer
([ADR 0144](0144-python-via-ty.md)). What connects them is still missing: something that opens an editor's file on its
server and keeps it in sync, tells the user when the server is missing, installing, stopped or waiting for the trust,
restarts servers when their executable changes, and gives the next features (navigation, completion, hover,
diagnostics, rename) one place to attach to and the popups they share. Three packages build on it in parallel, so the
attachment point must let each add its feature without editing the others' code.

## Decision
- **Module `code-intelligence`** (package `dev.sluide.codeintelligence`), in the editor family: it works inside the
  code editors. It depends on `file-viewers` and `language-servers` (`api`), `project-data` (`api`, for
  `InstallPrompts`) and `background-tasks`. Root package: `CodeIntelligence` and `InstallPrompts` (what `ide` uses);
  `binding` (the binding, the feature hook, LSP conversions), `server` (banners, restart item), `ui` (popups, hover).
  Its one Spring bean is the singleton `InstallPrompts`; the rest are plain classes `ide` creates per window.
- **Extension:** `CodeIntelligence(languageServers, prompts)`, one per window, is a `CodeEditorExtension`
  ([ADR 0108](0108-code-editor-extensions-and-context-menu.md)). It attaches to every code editor and binds it while
  `LanguageServers.specFor(file)` names a spec (inside the project folder, matching file name). `editor.file` is
  followed: a rename to or from `.py` binds or unbinds, a move within the language keeps the binding and sends
  `SyncedDocument.moved(to)`, a move out of the project unbinds. The extension's handle unbinds when the editor is
  disposed. Each editor has one context menu provider for its life, asking the current binding for items: the editor's
  menu providers cannot be removed, and a file renamed back and forth binds again.
- **Binding:** `DocumentBinding` opens the file (`documents.open(file, languageId, editor.text)`), sends every
  `TextChange` as a `DocumentChange` (with `editor.text` for the resync fallback), `onSaved` as `saved()`, and closes
  the document when it ends; it also calls `ensureStarted()`, so a new editor retries a server that was missing or
  untrusted. It exposes the editor, the spec, the window's `LanguageServers`, the session, the `SyncedDocument`, hover
  providers, context menu items and handles that live as long as the binding, and conversions on the document's copy:
  `positionOf`/`offsetOf`, `rangeOf(start, end)`, `offsetsOf(Range)` (`start until end`), `editOf`/`editsOf` (LSP
  `TextEdit` → `OffsetEdit`), `positionParams(offset)`, `documentId`. `SourcePosition` and `toSourcePosition()` /
  `toSourcePositions()` turn `Location`s and `LocationLink`s (the link's selection range) into a file, line and column
  for `FileViewHost.openFile`, dropping URIs that are no local file.
- **Feature hook:** `fun interface BindingFeature { fun attach(binding: DocumentBinding): AutoCloseable? }`. The list is
  `builtInFeatures` in `CodeIntelligence.kt`: the server banner, the restart item, the hover popup; each later feature
  adds one line. Features attach in that order after the document is open (so hover providers are asked in that
  order) and their handles close in reverse when the binding ends; one that throws is logged and left out.
- **Banners** (`ServerBannerModel`, `noticeFor`, `ServerBanner`), one per editor at a time, styled as the code view's
  banners (`editor-banner`). While the installer is not ready its notice wins: Missing ("Code intelligence for Python
  needs ty (14 MB download)." with Install, Not Now, Don't Ask Again), Installing (progress bar, Cancel), Failed ("ty
  could not be installed: …" with Retry, Not Now; or, when `ServerAvailability.Failed.canRetry` is false because only a
  setting can help, such as an unusable custom path or no build for the platform, the message and "Change it in
  Settings → Languages → Python." with Not Now only). Then the server's state: `Failed` ("The Python language server
  stopped: …" with Restart), `Untrusted` ("… waits for this project to be trusted.", no button). Nothing for a server
  without a command and without an installer. Install passes the window's `BackgroundTasks` (window service). Not Now
  is a set of spec ids of the window, gone with a restart; Don't Ask Again is `InstallPrompts`: an observable set read
  on first use and written off the FX thread to `shared.json` as `{"codeIntelligence": {"installDeclined": ["python"]}}`
  ([ADR 0101](0101-shared-data-file.md)), so every window's banners follow it. Both put off only the installer's
  notices; Settings → Languages → Python still installs. The tool's name comes from `ServerInstaller.toolName` (default
  `null`: "its language server"), added to the installer API of ADR 0142; ty's installer says `ty`.
- **Restarts:** `CodeIntelligence` follows each installer: `onCommandChanged` restarts a server that has been started
  (Starting, Running, Restarting, Failed), not one that is stopped, missing or untrusted; availability turning `Ready`
  calls `ensureStarted()` if an editor is bound to that spec. "Restart Python Language Server" in a bound editor's
  context menu restarts it, disabled with the reason (not started, not installed, project not trusted).
- **Popups** (`ui`, internal to the module): `CaretPopup<T>` is a list in a `javafx.stage.Popup` at an anchor range,
  below it and above when it does not fit the screen (`popupPosition`), with a cell (label, secondary text, icon),
  an optional detail pane beside the list, a placeholder ("Searching…", "No results", a note) that wraps onto as
  many lines as its text needs, the popup growing to fit (placed again when it no longer fits below), and items that
  may change while it shows (an item the user chose with a moving key or a click stays selected if still there, else
  the first is; a hide forgets the choice; `PopupListModel`, amendment 2026-11-28 (2)). The focus stays in the editor: Up/Down (wrapping), PageUp/PageDown, Home/End, Enter, Tab (optional) and Escape are editor key bindings
  taken while it shows, a click selects and a double-click takes. `HoverPopup` stacks the sections of the binding's
  `HoverProvider`s (`fun hover(offset, done: (List<Node>?) -> Unit): AutoCloseable`, asynchronous, shown as they
  arrive in the providers' order) after the mouse rests on a character for 500 ms (`HoverModel`), and at the caret on
  F1 (the rest opens nothing while a quick-fix list or caret note shows); another character (except on the way to
  the popup), typing, scrolling, a click, Escape and a quick-fix list or caret note showing hide it (ADR 0196). Both
  hide on a click outside, when the editor loses the focus or scrolls (a wheel turn, another first line shown), and when the
  window moves, is minimized or loses the focus; an edit of a shown line places them again at their anchor
  (`EditorPopupWindow`). Their stylesheet is added to the popup's content, as popups do not inherit the editor's; it
  uses only looked-up colours.
- **Popup owner:** `ExtensibleCodeEditor.popupOwner` (added to the API of ADR 0141, default `null`) is the text area
  while it is in a scene; `EditorPopupWindow` shows popups in its window and follows its focus and scene. A popup does
  not hide on Escape by itself (`hideOnEscape` off): JavaFX would hide it and pass the key on to the editor, closing an
  open find bar as well; the popups' Escape bindings take the key instead. Nothing in a popup is focus traversable, so
  a button or link in a hover or detail section never takes the focus, Enter or Space.
- **Window close:** after `close()`, `CodeIntelligence.extend` extends no editor any more.
- **`ide` wiring:** `CodeIntelligenceWiring` (`ide/.../codeintelligence`, a window bean) creates the window's
  `LanguageServers` (every `LanguageServerSpec` bean, the project folder of `ProjectService`, the trust gate
  `ProjectTrust.awaitAllows`, the `FileWatcher`), registers it as a window service
  ([ADR 0070](0070-window-services.md)), gives `MainWindow` the extension for the `CodeEditorExtensions` block, and is
  closed by Spring when the window's scope is destroyed, after `MainWindow.dispose` closed the tabs (so the documents
  close before the servers stop). `MainWindow` grows by five lines.
- **Threading:** everything here runs on the FX thread and never waits: requests are asynchronous, results come back
  on the FX thread. The logic is in plain classes and functions (`noticeFor`, `ServerBannerModel`, `HoverModel`,
  `HoverQuery`, `PopupListModel`, `popupPosition`, `restartBlocker`), tested without a toolkit
  ([ADR 0084](0084-testability-logic-out-of-controls.md)).

Rejected:
- **One feature switch in the extension:** every package would edit the same `when`; a list of `BindingFeature`s costs
  one line each.
- **Restarts in `ide`:** the rule "only servers that were started" is logic and belongs where it can be unit-tested.
- **The popup owner from the text area's events** (the source of the events the editor's filters see): needs an event
  before the first popup, and a node the API does not name; `popupOwner` names it.

## Consequences
- Python files get document sync, the banners and the restart item as soon as ty is installed; navigation,
  completion, hover content and diagnostics are features that attach to the binding (ADRs 0146–0148).
- Every code editor gets the extension's file listener and one context menu provider, also those of other languages.
- The API names one node, the text area, for popups only; extensions still add everything else through its members.
- Hover and caret popups do not follow the editor font; they use the UI font.
- Listed in [../index.md](../index.md).

## Amendment 2026-11-21: completion sources for editors no server serves
JShell ([ADR 0191](0191-jshell-engine.md)) can complete a `.jsh` file from its own analysis, but it is no language
server: it speaks its own protocol, and a `.jsh` scratch lies outside every project folder a server would serve. Its
completion should still look and act like the servers' (popup, keys, matching, the accept rules of
[ADR 0147](0147-completion-signature-help-and-docs.md)).
- **API** (root package): `fun interface CompletionSource`, whose
  `complete(editor, caret): CompletableFuture<SourceCompletions>?` answers, with the plain DTOs
  `SourceCompletions(anchor, items)` and `SourceCompletion(label, insertText = label, detail)`: whole-document UTF-16
  offsets, no lsp4j type, so a module offering completion needs nothing of LSP and `code-intelligence` nothing of it.
  `null` means "nothing for this editor now". `complete` is called on the FX thread; the future may complete on any
  thread.
- **Binding:** `CodeIntelligence.addCompletionSource(appliesTo: (Path) -> Boolean, source): AutoCloseable`. The
  `EditorAttachment` of an editor whose file no `LanguageServerSpec` serves gives it the completion of the first
  registered source that applies, following renames as it does for servers (`a.jsh` renamed to `a.txt` loses it, back
  gains it), and the sources added or removed later; a served file never asks a source. Such an editor has no
  `DocumentBinding`, so no other feature (banners, hover, menu items) attaches. The handle and the attachment close
  the source's completion; the window's `CodeIntelligence.close` closes the attachments.
- **One model, two backends:** `CompletionModel` asks an internal `CompletionBackend`; `LspCompletionBackend` is the
  former code (requests, resolve, `RequestSlot`s), `SourceCompletionBackend` turns an answer into lsp4j
  `CompletionItem`s inside the module: a `textEdit` from the anchor to the request's caret (positions on the request's
  text, so the accept rules for text changed since apply unchanged), `sortText` in the source's order. The answer is
  complete: typing on filters it, without asking again. Trigger character: `.`. No resolve.
- **Threads and timeout:** the answer hops to the FX thread (`Platform.runLater`) before the model sees it. No answer
  within 2 s, a failed future and `null` count as a failed request: "Searching…" closes as with a server's error. A
  newer request (typing while the first answer is awaited asks again after the debounce) or the end of the completion
  drops the older one's answer and failure, as `RequestSlot` does for a server; `CompletionBackend` promises this, so
  the model no longer checks it itself.
- **`ide`:** `JShellCompletionSource` (in `ide/.../codeintelligence`) is registered by `CodeIntelligenceWiring` for
  `.jsh` files; it asks the `JShellFileView` that `EditorArea.viewOf` gives for the editor's file and puts JShell's
  smart items first, each group in JShell's order.

Rejected: a fake language server for JShell (a protocol translation for one request, and a server spec would also
bring banners and the restart item); passing lsp4j `CompletionItem`s through the API (every source would depend on
lsp4j); `appliesTo(editor)` instead of a file predicate (a rename could not be followed without asking again).

## Amendment 2026-11-28: trigger characters per source, filtering after a fixed part
An `.http` source ([ADR 0195](0195-http-file-completion.md)) completes `{{` variables, `$uuid`-style dynamic
variables, header names and values: it needs other trigger characters than `.`, and it anchors its items before the
word the popup filters by (`$` and `-` and `/` are no word chars), so `$uu` matched against `$uuid` would only be a
subsequence match.
- **Trigger characters:** `CompletionSource.triggerCharacters` (default `listOf(".")`, so the interface stays a
  `fun interface` and JShell's source keeps `.`); `SourceCompletionBackend.triggerCharacters()` returns it. Typed alone,
  each asks the source at once, as a server's trigger characters do; only the source's list counts.
- **Fixed part:** when a source's anchor lies before the word at the caret (`wordStart`, ADR 0147's word chars),
  `sourceItems` sets an item's `filterText` to its label without the fixed part, the text from the anchor to the word
  start, if the label starts with it ignoring case (`$uu` and `$uuid`: `uuid`; `Content-T` and `Content-Type`: `Type`;
  `application/j` and `application/json`: `json`); otherwise, and without a fixed part, `filterText` stays unset. A
  source returns only items whose label starts with the fixed part (KDoc of `SourceCompletions.anchor`). An anchor on an
  earlier line counts from the caret line's start. The `textEdit` still replaces from the anchor; `sortText` keeps the
  source's order.

Rejected: a `filterText` field in `SourceCompletion` that the source fills (the backend knows the word rule the popup
filters by; a source should not have to repeat it).

## Amendment 2026-11-28 (2): a selection the user did not make does not stay
The `.http` trigger characters (`-`, `/`, `$`) close the completion at the typed character and reopen it at once with
an empty filter, whose first item is selected. Typing on re-ranks the list, and the old rule (the selected item stays
if it is still there) kept that first item selected though a better match moved to the top: after `Cont` and `ent-T`,
Enter inserted `Content-Disposition`. Language servers showed the same after `foo.` and typed letters.
- **Rule:** across `PopupListModel.setItems` (without `keepIndex`) only an item the user chose stays selected: by Up,
  Down, Page Up/Down, Home, End or a click (`move`, `page`, `first`, `last`, `select`). Otherwise the first item is
  selected, the best match, as the lists come ranked. A choice whose item is gone is forgotten, and so is every choice
  when the popup hides (`CaretPopup`, `SearchPopup`: `forgetChoice`), so a reopened list never inherits one.
- **App selections:** `SearchPopup.setItems(items, selected)` (the symbol at the caret in the file structure) uses
  `selectForApp`, the app's choice: it does not stay across the next `setItems`; the view passes it again.
- `keepIndex` (`TargetPopup` updates) is unchanged. `CompletionFeature.refreshDetail` sets the same items again
  without it: the user's choice stays, else the first, which is what was selected.

## Amendment 2026-11-29: hover and status sources, their banner, `refreshSources`
JSON Schema support (round 4 of the JSON/YAML work) needs, in editors no server serves, documentation of the key under
the mouse, a crumb naming the schema with a menu (choose another, none), a banner offering a download, and a way to run
the checks again when the schema changes while the text does not. `code-intelligence` stays free of JSON and schemas:
two more kinds of in-process source, each registered and followed through renames like the others (`FollowedSource`,
the first registered that applies, detached by a rename to a served file or one no source applies to, told of a rename
it stays for).
- **Hover source** (`HoverSource.hover(file, text, offset, cancelled): String?`, Markdown or `null`;
  `addHoverSource(appliesTo, source)`, the list in `HoverSources`): a `SourceHoverProvider` takes a snapshot on the FX
  thread, asks the source on a virtual thread and renders the answer with `MarkupView`/`markdownBlocks` (ADR 0147);
  blank Markdown and a failure (logged with the exception's class only) answer nothing. A change of the text, a rename,
  the detach and closing the question (the mouse moved on) set its `cancelled()` and drop the answer.
- **One hover popup per source editor** (`ui/SourceHoverPopups`): the diagnostics source's provider and the hover
  source's share it, the diagnostics' section first (`SourceHoverSection`) whichever attached first; it is attached
  with the first provider and closed with the last. So an editor with only a hover source has the popup (F1, the
  mouse's rest) too, and one with both has one F1 binding.
- **Status source** (`StatusSource.status(file, text, cancelled): SourceStatus?`; `SourceStatus(label, tooltip,
  actions, banner)`, `StatusAction(label, run)` with `run(editor)` on the FX thread, `SourceBanner(message, actions)`;
  `addStatusSource`, the list in `StatusSources`): run by a `SourceRunner` like the key paths (at once, `sourceDelay`
  after the last change, single flight, a result for an older text dropped, a failure counting as `null`); what shows
  stays while a newer text waits. `status/SourceStatusItem` (behind `StatusView`, so tests without a scene leave it
  out) shows the label as a status item that grows over the rest of the bar with the label at its right end, so it sits
  at the right end of the key path crumbs' row; when a key path source attaches anew its crumbs would land behind it,
  so `EditorAttachment` then calls `AttachedStatus.keepLast()`, which adds the item again at the end (amended by 0213:
  the item is in the status line's source zone and the crumbs in its place zone, so neither the growing nor
  `keepLast` exists any more). A left-click on
  the label opens a `ContextMenu` of the actions; the tooltip is the status's. `null` takes the item out of the status
  line and the banner away.
- **Banner:** one editor banner per status source (`editor-banner`, `code-intelligence-banner`, as the server banners
  above), the message wrapping and a button per action that takes no focus. The same message and action labels keep
  the shown banner, its buttons running the newest actions, so a click or the hover is not lost to a rebuild.
- **`CodeIntelligence.refreshSources(file)`** (FX thread): every editor showing that file (paths compared
  normalized) runs its diagnostics and status sources again at once, without the delay (`SourceRunner.rerun`, the
  version raised, what shows kept until the result), and its hover source drops the answers out and asks again for the
  place the popup shows or was asked for (`HoverModel.refresh`: hidden until the providers answer).
  `AttachedSource.refresh()` does nothing for key path and format sources.

Rejected: a hover section from the diagnostics source (a source of documentation is not one of findings; the two may
come from different modules); a status item next to the crumbs inside the key path item (an editor with a schema and
no key paths would have no row); an editor API for ordered status items (a change in `file-viewers` for one case that
the re-add covers; ADR 0213's status zones are that API now); rebuilding the banner on every run (it reruns after each pause in typing).

## Amendment 2026-11-30: contributions

The window's wiring in `ide` no longer registers language-specific sources itself. A window-scoped bean implementing
`IntelligenceContribution` (`contribute(window: IntelligenceWindow): AutoCloseable`) adds its sources to the window's
`CodeIntelligence` and its editor extensions through `IntelligenceWindow.addEditorExtension`; `CodeIntelligenceWiring`
injects the list, calls each once when it is built (`IntelligenceContributions`), exposes the added extensions after its
own and closes the handles in reverse order before the intelligence. `JShellCompletionSource` and
`HttpCompletionSource` moved into the `jshell` and `http-client` modules with their contributions; the JSON and YAML
sources, the schema copies and `JdtlsLogExtension` are contributed from `ide` (ADR 0203 moves them further).
`IntelligenceWindow.viewOf` replaces a plain reload callback, because JShell completion needs the view. Order among
contributions is `@Order`: the jdtls log first, then JSON and YAML.

Note (2026-12-01, [ADR 0203](0203-editor-modules-per-file-type.md)): the module `code-intelligence` is `modules/editors/editor-intelligence`, package `dev.sluide.editors.intelligence`.

## Amendment 2026-12-20: binding features of other modules

`CodeIntelligence.addBindingFeature(specId, feature)` gives the bindings of one server (by `LanguageServerSpec.id`) a
feature of another module, bound now and later, after the built-in features and for the binding's whole life (served
or not; the feature follows `served` itself); its handle detaches it from every binding (`binding/AddedFeatures`). The
first user is rust-tests' runnables of rust-analyzer ([ADR 0217](0217-test-runs-and-rust-tests.md)).
