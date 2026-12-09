# 0209. Live preview: previews follow the unsaved text

- Status: accepted (the engine, the switch with its persistence and controls; the consumers, the in-place updates and the
  formats follow in their own changes); amends [0017](0017-webview-previews.md) and
  [0197](0197-key-paths-at-the-caret.md) (the page's menu without a node); see [0130](0130-soft-wrap.md),
  [0070](0070-window-services.md), [0054](0054-keep-source-files-small.md), [0190](0190-pages-reach-webkit-with-astral-chars-escaped.md)
- Date: 2026-12-09

## Context
Every preview rendered the saved text (`source.savedText`) on save, on the FX thread, by replacing the whole WebView
page. The user asked for previews that follow the unsaved text while typing. Two spikes measured today's pipeline and
in-place updates (Linux arm64, Xvfb, software rendering, JDK 25, JavaFX 27; absolute numbers differ on macOS, the
ratios hold):
- Building the page string is cheap, 0.3-60 ms even at the size caps, and every renderer ran on a plain thread.
  `Preview.load` itself must stay on the FX thread (`FoldState.read`, `TableState.read` use the engine).
- The page load (`loadPage` to `SUCCEEDED`, scripts done) is the cost and blocks the FX thread: JSON 18k chars
  43 ms, 180k 248 ms, 910k 1.5 s, 1.8M 6.4 s; XML 308k 464 ms, 1.56M 4.3 s; CSV 1000 rows 210 ms, 10000 rows 1.5 s;
  Markdown plain 100k 74 ms, 400k 368 ms; Markdown 20k with math, 3 Mermaid and 2 PlantUML diagrams 227 ms; Mermaid
  files of 10/50/200 nodes 88/190/580 ms (the 3.5 MB library parsed again on every load, about 70 ms of it); PlantUML
  renders in the background in 11-61 ms and stalls the FX thread at most 30 ms. A full reload fits about 20 ms +
  1.5 ms per 1000 characters (JSON, YAML, XML, CSV, plain Markdown), superlinear above about 1 MB.
- Replacing the body in place (`innerHTML`, `replaceChildren`, `DOMParser`) stalls 0.55-0.65 times as long on medium
  pages and as long or longer from about 300k characters (re-layout of the whole body). A DOM diff of the changed
  nodes ("morph") stalls 0.13-0.25 times as long on big pages and keeps selection, folds, scroll position and zoom:
  one-character edit, full vs morph (latency/stall median ms): JSON 180k 295/251 vs 55/36, JSON 910k 1573/1448 vs
  303/188, YAML 131k 272/207 vs 65/45, XML 1.56M 2922/2700 vs 413/346, Markdown 100k 175/134 vs 73/37, Markdown with
  math and Mermaid 20k 213/145 vs 23/12. Morph fits about 25 ms + 0.3 ms per 1000 characters (JSON up to 910k, YAML,
  XML) and 18 ms + 0.6 ms per 1000 for Markdown.
- Mermaid files and Bicep save only the library parse (40-55 ms) in place, about 55 ms + 89 ms per 1000 characters;
  CSV gains nothing in place.
- Invalid text: no renderer throws; JSON, YAML, XML and notebooks return an error page in a few ms.

## Decision
- **Switch:** `LivePreview` (editor-preview, root package) with `enabled: BooleanProperty` (FX thread), one user-wide
  switch, on by default, like Soft Wrap (ADR 0130). A `PreviewFileView` binds its own `liveEnabled` to it on the first
  host whose window has it as a window service (ADR 0070) and unbinds on dispose; without such a host (tests, embedded
  views) the view keeps a switch of its own that is **off**, so every test that does not turn it on sees the old
  update-on-save. It is persisted like Soft Wrap: `"preview": {"live": false}` in `shared.json` (ADR 0101; only `false`
  is written, other fields of `preview` stay), read on first use, written off the FX thread with changes within 300 ms
  coalesced and a pending write flushed on quit. `MainWindow` registers the bean as a window service next to
  `SoftWrap`. The controls: an icon-only Live Preview toggle (flash icon) in the toolbar's first group after the
  preview's toggles and before Export, and a Live Preview check item in the page's context menu, both for previews
  with a `liveUpdate` only; the toggle looks dimmed and says "too large for this file" while `liveBlocked`.
- **What updates:** while the switch is on, the preview has a `liveUpdate` and its side shows (Split, Preview), the
  view renders the editor's text (`source.text`) once typing has paused for the debounce; each edit restarts it
  (`PauseTransition.playFromStart`). Switching from Source to Split or Preview, turning the switch on and showing a
  stopped page again render the current text at once; turning it off renders the saved text. Save, reload from disk,
  move and rerender go through the same path.
- **Mechanism per format** (`Preview.liveUpdate: LiveUpdate?`, null: save-only): MORPH (diff the new body into the
  page: JSON, YAML, XML, Markdown), SWAP (replace the body and draw the diagram again: Mermaid files, Bicep), RELOAD
  (the page built off the FX thread, loaded whole: CSV, cookie jars, PEM, SVG, notebooks), LOAD (the preview's own
  `load` with the editor's text, which is async or cheap already: PlantUML, the workflow graph, HTML). In this first
  step MORPH and SWAP are applied like RELOAD; the in-place path adds them, falling back to a full load when the page's
  `frame` differs from the shown one's.
- **Threading:** for MORPH, SWAP and RELOAD previews the view calls `Preview.prepare(engine)` on the FX thread (what
  the build needs of the shown page, e.g. its folds), then `Preview.build(text, file, dark, root, state)` on one shared
  build thread (`NamedThreads.single("preview-build")`), then applies the `BuiltPage` on the FX thread; also on save,
  with the switch on or off, and never `load`. The newest request wins (`PageBuilds`): a queued build of an older text
  is skipped, a finished one dropped. A build that throws (also an `Error`, e.g. a library that fails to start) stops
  the preview with "The preview could not be shown: <message>", as a failed `load` does. LOAD previews and those
  without `liveUpdate` get `load` on the FX thread as before. `PreviewPage.built` gives a page's `html` (what `render`
  gives), its `body` content and its `frame`, a string that names everything else (assets in order, text marks,
  title, extra styles, body classes without `dark`, body attributes), equal for two texts that need the same frame.
- **RELOAD formats (done):** CSV/TSV and cookie jars (`prepare` reads the table's sort and filters, `build` gets them as
  `state`), PEM and SVG build their page with their renderer and load it whole; their renderers return a whole HTML
  string, so the `BuiltPage` has a frame per format and the page's body. SVG reports a text that is not well-formed XML
  as `problem` (StAX with DTDs and external entities off, `SvgSyntax`). Notebooks follow with the fence session.
- **Invalid text:** a `BuiltPage` with a `problem` keeps the shown page if it is a valid one and shows "Showing the
  last valid text — <problem>" above it (a `LimitationBanner` of style class `preview-problem`, not focusable); a later
  valid page hides it. A view that shows no valid page (freshly opened invalid file, or one whose page is the parser's
  error page, or a stopped one) loads the problem page, the parser's error page, without the notice. The same on save.
  LOAD previews report through `Preview.onProblem` (registered once by the view, before the first load): a message
  shows the notice, null hides it; the preview keeps its page itself.
- **Budget** (`LiveBudget`, pure): the expected update is the measured time of the view's last live update, else
  the estimate of `Preview.liveCost` (default by mechanism: MORPH 25 ms + 0.3 ms per 1000 characters, SWAP 55 ms +
  90 ms, RELOAD and LOAD 20 ms + 2.5 ms; a preview whose updates grow faster overrides it: the Markdown preview is to
  give 25 ms + 0.6 ms). The debounce is max(1 s, 4 × expected update). An expected (estimate or measured) update over
  500 ms turns live updates off for that view (`liveBlocked`, shown only while the switch is on): edits then render
  nothing, saves render the saved text, until the text is shorter than 80 % of the length that was too slow, when the
  measurement is forgotten. Measured is a live build's time from the start of its build to its page's `SUCCEEDED`;
  builds on save are not measured, nor are LOAD previews (their page may arrive long after `load`, e.g. PlantUML's, so
  a `SUCCEEDED` says nothing about their cost): they go by the estimate. The floor and the limit are constructor
  parameters of the view (`liveFloor`, `liveLimit`).
- **The shown text:** `PreviewFileView.shownText` is the text the shown page was built from (for LOAD previews the one
  given to `load`), `pageIsCurrent()` whether it equals the editor's text. The double-click jump and the highlight
  mirror use page offsets only while the page is current (before: while the source had no unsaved changes; with the
  switch off the same), Copy Formatted and the exports use the shown text (the saved text while none is shown), and
  the preview menu gets `previewMenuItems(offset, current)` (the offset is the page's, `current` is
  `pageIsCurrent()`; the key path menu offers its items while current).
- **Lifecycle:** dispose stops following the switch and drops pending builds and their results; a stopped page drops
  them too, hides the problem notice and renders nothing until shown again; `wipe()` drops them, hides the notice (it
  quotes the parser's message) and scrubs jsoup's pools (`ParserCaches.kt`) on the FX thread and, after the builds
  already queued, on the build thread; for every view, not only confidential content, as scrubbing more is harmless.
  Showing a stopped page again, a move and a rerender ask the budget too, so a text that grew too large while the
  view was stopped is not built live.
- The engine lives in `LiveUpdates.kt` (switch, debounce, budget, builds), `PageBuilds.kt` (newest wins, FX-free) and
  `LiveBudget.kt`, and the problem notice's rule in `LastValidPage.kt`, so that `PreviewFileView` stays under 600
  lines (ADR 0054).

- **The page's menu without a node (amends ADR 0197's "no node, no menu"):** for a preview with a `liveUpdate`, a
  right-click anywhere on the page shows the menu, with the source extensions' items only where the pointer is over a
  node with `data-offset`, and the Live Preview item always (below a separator when there are items above it).
  Previews whose pages have no `data-offset` nodes (Mermaid, images, HTML) could not reach the item otherwise. The
  WebView's own menu stays off, a keyboard-triggered request is still ignored, and the menu is never empty. A
  save-only preview keeps the old rule: no node, no menu, and the request is not consumed.

## Consequences
- Every preview that builds pages has them built off the FX thread, also on save: a slow renderer no longer blocks
  typing. The page load itself still runs on the FX thread; the budget keeps large files to save-only.
- The budget's estimates were measured on Linux with software rendering; macOS differs. The measured time of the
  last update corrects them after the first live update, but not for LOAD previews (never measured) nor for a view
  whose estimate blocks it before any update was measured: those keep the estimate.
- Tests that do not turn the view's switch on keep the old behaviour; tests of live updates use `FakeLivePreview`
  (editor-preview's test fixtures) with short delays.
- Listed in [../index.md](../index.md).
