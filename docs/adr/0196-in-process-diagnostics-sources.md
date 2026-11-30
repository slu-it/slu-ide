# 0196. In-process diagnostics sources for editors no language server serves

- Status: accepted; amends [0145](0145-code-intelligence-module.md) (a second kind of source beside the completion
  sources) and [0148](0148-diagnostics-quick-fixes-semantic-highlighting.md) (the gutter column kept by one shared
  accessor, a registry of each editor's diagnostics); amended by [0197](0197-key-paths-at-the-caret.md) (the scheduling
  moved into
  `SourceRunner`, placing off the FX thread, `AttachedDiagnostics` became `AttachedSource`) and
  [0198](0198-format-sources.md) (a source closed with its editor gives the menu no items) and
  [0145](0145-code-intelligence-module.md) (amendment 2026-11-29: the hover popup shared with a hover source's section,
  `refreshSources` running the analysis again at once); see
  [0195](0195-http-file-completion.md),
  [0084](0084-testability-logic-out-of-controls.md); amended by [0203](0203-editor-modules-per-file-type.md)
- Date: 2026-11-28

## Context
JSON and YAML have no language server, so mistakes in them show only in the preview after a save, and text that
parses but is probably wrong (duplicate keys, `no` read as false) shows nowhere. The checks can run inside the app on
the editor's text, as the `.http` completion does ([ADR 0195](0195-http-file-completion.md)); their findings should
look and act like a server's diagnostics (underline, gutter icon, hover section, ADR 0148), without a fake language
server and without `code-intelligence` knowing JSON or YAML.

## Decision
- **API** (root package, `DiagnosticsSource.kt`): `fun interface DiagnosticsSource` with
  `analyze(file, text, cancelled): List<SourceDiagnostic>`, called off the FX thread on a snapshot, returning early
  once `cancelled()` is true; `SourceDiagnostic(start, end, severity, message, code, fixes)` with whole-document UTF-16
  offsets into the analysed text, `SourceSeverity` (`ERROR`, `WARNING`, `INFORMATION`) and `SourceFix(title, edits)`
  (`OffsetEdit`s into the analysed text). No lsp4j type, as for the completion sources.
- **Registration:** `CodeIntelligence.addDiagnosticsSource(appliesTo, name, source): AutoCloseable` (FX thread). The
  list lives in `DiagnosticsSources`; the `EditorAttachment` of an editor whose file no `LanguageServerSpec` serves
  shows the first registered source that applies, next to its completion source. Adding or closing a handle attaches
  or detaches live; a rename to a file that no source applies to, or to a served one, detaches (the running analysis
  cancelled, the overlay cleared, the gutter pointed away, the hover gone), a rename back attaches again. A rename
  the same source stays for is told to it (`AttachedDiagnostics.fileChanged`, now `AttachedSource`, ADR 0197), as a
  source may read the name (JSON's
  dialect from the extension): the version is raised, so a result out now is dropped, the running analysis is
  cancelled, what shows goes, and a new analysis starts at once, or when the one out has ended.
- **Scheduling** (`SourceDiagnosticsRunner`, one per attached editor): one analysis at once when it attaches, then
  one after each change with the delay `sourceDelay(length) = max(300 ms, 200 ms per MiB)` (MiB = 1 048 576 chars;
  "always check, slower", no size limit), counted from the last change. The length is followed through the changes,
  so a keystroke does not read the whole text. At most one analysis per editor is out: a change sets its `cancelled()`
  to true, and the next one starts when the delay has passed and the one out has ended, never beside it. Each run
  takes `editor.text` and a version (a counter the runner raises on each change); a result for another version is
  dropped, only the version decides. A source that throws is logged at WARNING with the source's name and the
  exception's class only (its message may quote the text) and shows nothing; the next change runs it again. The
  analysis runs on an injected `Executor` (a virtual thread per run), the result comes back through an injected
  `dispatch` (`Platform::runLater`), the delays through the `schedule` of the other features (`fxDelay`); everything
  but `analyze` runs on the FX thread (and, since ADR 0197, the placing below), and a result that arrives after the
  detach is ignored.
- **Conversion** (`placeSourceDiagnostics`): each finding becomes an lsp4j `Diagnostic` (severity mapped, message,
  `source` = the registered name, `code`, `data` = its `List<SourceFix>`, no `range`, as it never goes to a server) and
  a `PlacedDiagnostic` with offsets clamped to the text and an empty range `widened` as in ADR 0148. So the underlines
  (`diagnosticRanges`, layer `ci-diagnostics` with `followEdits`), the gutter (`lineMarkers`) and the hover
  (`hoverContent`, read as `JSON · duplicate-key`) work unchanged. While the next run is pending, the shown
  diagnostics follow the edits with `followEdit`, as a server's do.
- **Shared gutter:** the per-editor gutter map moved out of `DiagnosticsFeature` into `gutterOf(editor)`, which both
  the LSP feature and the source feature use: an editor has one 12 px column for its life, also across renames
  between a source's file and a served one. The gutter gets the diagnostics with a line lookup instead of the text:
  `editor.positionOf(offset).line` for a source (the editor's paragraphs, so a keystroke never joins the whole text),
  one line index over the document's copy, made only when a diagnostic asks, for a server.
- **Hover split:** `HoverFeature.attach(editor, providers)` runs the popup and its model without a `DocumentBinding`;
  the binding path calls it with the binding's providers. A source-attached editor's hover has the diagnostics'
  provider (`diagnosticHover`) as its only one; F1 and the mouse rest work as in a served editor.
- **Registry** (`diagnostics/EditorDiagnostics`, internal, for Next/Previous Problem; the quick fixes of source
  diagnostics take their runner directly): per editor (entries removed when their handles close; nothing else removes
  them, as each holds its editor) the current `DiagnosticsOwner`, whose `diagnostics()` gives the diagnostics shown now, placed in the current text, and the hover that opens at an offset
  (`showHoverAt(editor, offset)`, as F1 does at the caret). `DiagnosticsFeature` and `SourceDiagnosticsRunner` own
  an editor's diagnostics while attached, `HoverFeature` registers the hover; a handle closed late leaves the newer
  owner. A source's owner is the runner, whose `analysedVersion` (the version of the text the shown diagnostics were
  made for) and `version` (the current one) tell whether the offsets of their fixes still fit the text;
  `fixesAt(start, end)` gives the fixes of the diagnostics there (the overlap rule of the quick fixes in ADR 0148), or
  `null` while the text changed since they were found.
- **Quick fixes** (`quickfix/SourceQuickFixes`, decided here): a source-attached editor gets Alt+Enter and "Show
  Quick Fixes" (shown always, accelerator text only) from the runner's `fixesAt` at the selection, listed in a
  `CaretPopup` of the `SourceFix`es themselves (`QuickFix` is bound to an lsp4j code action), an identical fix of two
  findings once. `null` (text changed) shows "The text changed. Ask for the quick fixes again.", before the first result
  (`runner.checked` false) "The file is still being checked. Try again in a moment."; choosing checks the
  version again, then `applyEdits` as one undo step, "The fix could not be applied." if it refuses. The controller
  is made and closed with the source's attachment, its menu item reaches the editor's one provider through
  `AttachedDiagnostics.menuItems` (now `AttachedSource`, ADR 0197). Edits that do not fit the text (a source's bug) show
  the "could not be applied"
  message, as a refusal does.
- **One caret overlay per editor** (`ui/CaretOverlays`, internal, FX thread): the hover popup, the quick-fix lists
  (LSP and source) and the caret notes (problem navigation, source quick fixes, rename, File Structure) replace each
  other. Each registers per editor whether it shows and a `hide`, and calls `shown()` first when it shows
  (`CaretNote.show`, `QuickFixes.show` and its notice, `SourceQuickFixes`' list, and the hover's key paths F1/F2 in
  `HoverFeature`, as soon as they ask), which hides the others; closing the handle unregisters. The mouse's rest hides
  none, but opens no hover while another overlay shows (`CaretOverlay.othersShowing`, asked by `HoverModel` when the
  rest ends), so a list stays when the pointer rests on text. So F2 then Alt+Enter leaves the list alone and one Escape
  closes it. Completion and signature help are not part of it.
- **Next/Previous Problem** (`diagnostics/ProblemNavigation`, `ProblemNavigations`): F2 / Shift+F2 are key bindings of
  every editor `CodeIntelligence.extend` extends, bound or not, and Navigate items. The pure rule `nextProblem` takes
  the sorted distinct starts of the errors and warnings of the editor's `DiagnosticsOwner` (no severity counts as
  error; information and hints skipped): forward the first start after the caret, else the first; backward the last
  before the caret, else the last. It moves the caret with `jumpTo` and opens the hover with `showHoverAt`. The
  consume rule: with an owner the key is always consumed (with a "No problems shown in this file" note at the caret
  when there is nothing to go to; the wording says what is shown, not that the file is clean, because a bound editor
  whose server does not run has an owner and shows nothing, and no server-state logic tells the cases apart); without
  one the binding returns `false`, so the key falls through. Other F2 users (explorer and branch tree rename, games,
  tables, the terminal) consume F2 on `KEY_PRESSED` before the menu accelerator runs; where they do not (no single
  entry selected) the accelerator finds no focused editor with an owner and does nothing. The Navigate items are
  disabled while the menu shows without such an editor (`CodeIntelligence.problemBlocker()`) and enabled again when it
  hides.

### JSON and YAML checks (module `json-yaml`)
- **Module:** `json-yaml` is a foundation library without Spring beans (package `dev.sluide.jsonyaml`), so later
  editing features (path at the caret, anchors, structure) can use it; `previews` is untouched. `code-intelligence`
  and `json-yaml` do not depend on each other; `ide` maps `Finding` (`start`, `end`, `FindingSeverity`, `message`,
  `code`, `FindingFix` with `TextEdit`s) to `SourceDiagnostic` in `JsonYamlDiagnostics.kt` and registers a JSON source
  (`jsonDialectOf(path) != null`) and a YAML source (`isYamlFile`) in `CodeIntelligenceWiring`, as for `.http` (ADR
  0195). The JSON source takes the dialect (`STRICT`, `JSONC`, `LINES`) from the path at each run, because a rename
  within the source runs it again.
- **JSON:** an own JSON(C) scanner and an iterative parser (no recursion, so 100 000 `[` cannot overflow the stack)
  with an offset on every token, `cancelled()` asked every 1024 tokens, and no dependency
  (the module's JSON needs none).
- **YAML:** SnakeYAML's events only: no composition and aliases are never expanded, so an alias bomb costs nothing;
  marks are converted from code points to UTF-16; the depth limit is 200.
- **Findings:** the first parse error (never silenced), `duplicate-key` (JSON warning, YAML error),
  `big-integer`, `comment`, `trailing-comma` with a fix, the YAML 1.1 traps `yaml11-boolean`, `yaml11-octal`,
  `yaml11-base60` and `version-float` with a Quote value fix, and `undefined-alias`; the list and messages are in
  [json-yaml-checks.md](../features/json-yaml-checks.md). At most 1000 findings per file.
- **`%YAML 1.2`:** a document that starts with this directive has no `yaml11-*` warnings. The rule is textual: the
  directive lines between the marks of the document start event are read, because SnakeYAML reports version 1.1 for
  both versions. `version-float` stays.
- **Not decided here:** silencing warnings, JSON5 and several parse errors at once stay on
  [the ideas page](../ideas/json-yaml-editing.md).

Rejected:
- **A fake language server per format:** a protocol translation for one notification, and a server spec would bring
  banners, the restart item and a project folder requirement.
- **Placing the findings without lsp4j `Diagnostic`s:** the hover, the gutter and the quick fix selection would need a
  second model beside the server's.
- **A second gutter map for sources:** a rename from a source's file to a served one and back would add a column that
  cannot be removed.
- **Starting a new analysis beside a cancelled one:** a source that ignores `cancelled()` on a large file would pile
  up threads while the user types.

## Consequences
- A module can show diagnostics in the editors without knowing LSP, and `code-intelligence` knows nothing of the
  formats it shows them for.
- A source's diagnostics on a big file arrive later (2 s after the last change at 10 MiB), and the text is copied once
  per run on the FX thread.
- A source's hover has only the diagnostics' section. Besides the diagnostics, such an editor gets only the source's
  quick fixes (Alt+Enter, Show Quick Fixes in the context menu) and, like every editor, F2 / Shift+F2; no banners.
- `ide` depends on `json-yaml` (a foundation module); the feature is described in
  [json-yaml-checks.md](../features/json-yaml-checks.md).
- Listed in [../index.md](../index.md).
