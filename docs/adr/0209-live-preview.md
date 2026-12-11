# 0209. Live preview: previews follow the unsaved text

- Status: accepted (the engine, the switch with its persistence and controls, the consumers, the in-place updates, the
  RELOAD formats, Markdown and notebooks, Mermaid files and Bicep, PlantUML, the workflow graph and HTML: every
  preview); amends [0017](0017-webview-previews.md), [0018](0018-html-preview-server.md) (the in-memory page),
  [0058](0058-markdown-html-export.md), [0166](0166-read-aloud-highlight-in-markdown-preview.md),
  [0193](0193-plantuml-engine.md) (the render queue skip), [0197](0197-key-paths-at-the-caret.md) (the page's menu
  without a node) and [0207](0207-toolbar-groups.md); see [0130](0130-soft-wrap.md),
  [0070](0070-window-services.md), [0054](0054-keep-source-files-small.md), [0190](0190-pages-reach-webkit-with-astral-chars-escaped.md)
- Amended by [0214](0214-clickable-task-boxes.md): a click on a task box updates the page at once
  (`LiveUpdates.changed`), without the debounce.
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
  `load` with the editor's text, which is async or cheap already: PlantUML, the workflow graph, HTML).
- **In place** (`InPlaceUpdates`, FX-free; `preview.js`): a MORPH or SWAP page is applied in place while the view's own
  page is loaded and the new page's `frame` equals the one loaded last; otherwise (another frame, a stopped, blank or
  foreign page, the first page) it is loaded whole. MORPH calls `sluide.morph(body)`: the body's children are paired by
  position (the spike's diff), equal ones stay untouched with the selection in them, ones of the same kind get the new
  attributes and are diffed further, others are replaced; a `<details>` keeps its open state, and a drawing an owner's
  script marked `data-drawn="<source>"` stays while the new element's source (`data-source`, else its text) is the
  same, with the new element's attributes set on it and none removed (a Markdown block's `data-line` moves on, the
  drawing's own attributes stay), else it is replaced whole (owner-neutral, as editor-preview names no format, ADR 0203; the Markdown and Mermaid
  scripts mark their drawings in their own changes). SWAP calls `sluide.swap(body)`, which replaces the body's content.
  The body is a Java argument (`JSObject.call`), never script text, and is prepared on the build thread as `loadPage`
  prepares a page (`prepareBody`: emoji spans and astral references, ADR 0190), so a morph meets the nodes a whole load
  makes. Inline scripts in the new body do not run (sanitised bodies hold none; a whole load would run them). After
  changing the DOM both call the callbacks registered with `sluide.onUpdate(callback)` (no arguments; owners' scripts
  typeset or draw the new nodes) and force a layout. The view then does by hand what a load's end does for the page:
  `syncScroll` in Split, `sluide.applyZoom()` on zooming pages, the highlight mirror's `loaded()`; the window, the
  bridge, the theme and the scroll position stay, and `loading` is not set (no load event follows), so the self-reload
  stop is unchanged. A page that arrives while a whole load runs waits until that load succeeds or is cancelled (the
  user left the page; a page loaded from a string does not fail) and then shows, in place or whole by its frame; a
  newer one replaces a waiting one; a stop, dispose and wipe forget the frame and the waiting page before the blank page
  cancels the load. A page whose morph or swap throws (`JSException`) is loaded whole.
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
  as `problem` (StAX with DTDs and external entities off, `SvgSyntax`). Notebooks (`NotebookRenderer.built`) report
  "Not a valid notebook: …", the text their error page shows, as `problem`.
- **MORPH formats (done):** JSON, YAML and XML (`JsonPreview`, `YamlPreview`, `XmlPreview`). Their renderers expose
  `built(...)`, a `BuiltPage` of the same html, the body content, a constant frame per format (the YAML Resolved page
  has its own, so toggling loads it whole and its folds, kept apart, apply) and the parser's message as `problem`;
  `prepare` reads the folds (YAML: the Resolved toggle and its fold map, as an immutable `State`), `build` is pure.
  `fold-tree.js` only defines functions, so a morph needs no re-init. Copy Formatted formats the shown text, so after an
  invalid save it formats the last valid page's text.
- **Markdown (MORPH, done):** `MarkdownRenderer.built` gives today's page through `PreviewPage.built`; its frame names
  the assets, which depend on the content (KaTeX only with math, Mermaid's and PlantUML's only with such a fence), so
  the first formula or fence of a page loads it whole, as intended. `liveCost` is 25 ms + 0.6 ms per 1000 characters.
  Known limit: a raw `<details>` in Markdown has no `data-path`, so a morph keeps the user's open state over an
  author's edit of its `open` attribute; the edit shows with the next whole load.
  Scroll sync (`data-line`), double-click to source (`data-o` of the shown text), the Read Aloud mirror, the table of
  contents, Export and front matter work as before, against the shown text.
- **Fence sessions off the FX thread (Markdown, notebooks):** a view's `FenceSessions` (and a notebook's
  `CommonMarkSession`) hold page state: the sessions that wrote a placeholder for the page being built, PlantUML's
  placeholders and the drawings kept while a fence is edited, whether the page has math. That state is confined to the
  build thread: `build` runs only there (one shared single thread, so builds never overlap), and the view never calls
  `load` for a preview with a `liveUpdate` but LOAD; the sessions are created on the FX thread before the first build
  is submitted (the executor's hand-over orders it), `close` on detach touches only `DiagramRenders`. The one state
  shared with the FX thread is PlantUML's `DiagramRenders` (cache, pending and asked keys): the build thread asks
  `get` while drawings arrive on the FX thread (`runLater`) and `detach` runs there. It is guarded by a lock of its
  own, held for no call of the engine's `render` nor of `rerender`, so neither thread waits for the other's work; an
  arrival the page asked for still runs `rerender` on the FX thread, which requests a new build, now an in-place
  update. Rejected: marshalling each `get` to the FX thread and waiting with a timeout (no deadlock, as the FX thread
  never waits for the build thread, but a build would stall behind a long page load on the FX thread, and a timeout
  would show "Drawing the diagram…" with no rerender to follow); a per-build session as the export uses (it would
  lose the drawings kept while editing and `DiagramRenders`' once-per-key requests, and its rerender rule). The
  highlighters are thread-safe (ADR 0203), jsoup's pools are per thread and scrubbed there by `wipe`; local images are
  read on the build thread.
- **Owners' scripts in place:** `math.js` typesets only `.math` without `data-drawn` and marks each with its TeX;
  `mermaid.js` marks a `pre.mermaid` with its source as soon as its drawing is asked for (a morph during the drawing then
  replaces an edited diagram whole instead of diffing into Mermaid's output, and an update while an earlier drawing
  runs does not queue it twice), draws only unmarked ones in its `onUpdate` callback, takes a drawing of the same
  source and scheme from a cache (up to 2 million characters of SVG, the oldest dropped first) when its ids are not in the page, marks
  linked nodes and applies the zoom for the new ones; a theme change draws all again. Both mark state with attributes
  only. `text-marks.js` builds its span index again after each update: a morph that only moves `data-o` attributes
  is no change its mutation observer watches, and the view marks before the observer would be told (found when Markdown went live).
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
  measurement is forgotten. Measured is a live build's time from the start of its build to its page's `SUCCEEDED`, or,
  in place, to the end of the morph or swap call, which forces the page's layout before it returns, so that the time
  holds the stall a user feels without waiting for a pulse (painting is left out); a page that waited for a whole load
  is not measured, as its time would hold the load's; the `FoldState.read` in a fold preview's `prepare` runs on
  the FX thread before the clock starts, so the measurement leaves it out (up to about 72 ms at 30k folds, not
  measured);
  builds on save are not measured, nor are LOAD previews (their page may arrive long after `load`, e.g. PlantUML's, so
  a `SUCCEEDED` says nothing about their cost): they go by the estimate. The floor and the limit are constructor
  parameters of the view (`liveFloor`, `liveLimit`).
- **The shown text:** `PreviewFileView.shownText` is the text the shown page was built from, set when a whole load
  reaches `SUCCEEDED` or an in-place update is done, not when a load starts: while WebKit still shows the previous page,
  a right-click, double-click or highlight would otherwise take its offsets as the editor's (found in review). For LOAD
  and save-only previews it is the text given to `load`, set then: their page may come long after (PlantUML keeps its
  old page until its render arrives), so that is the best guess. `pageIsCurrent()` is whether it equals the editor's
  text. The double-click jump and the highlight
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
- The engine lives in `LiveUpdates.kt` (switch, debounce, budget, builds), `PageBuilds.kt` (newest wins, FX-free),
  `LiveBudget.kt` and `InPlaceUpdates.kt` (in place or whole, the waiting page; FX-free), the problem notice's rule in
  `LastValidPage.kt` and the view's scroll handling in `PreviewScroll.kt`, so that `PreviewFileView` stays under 600
  lines (ADR 0054).

- **The page's menu without a node (amends ADR 0197's "no node, no menu"):** for a preview with a `liveUpdate`, a
  right-click anywhere on the page shows the menu, with the source extensions' items only where the pointer is over a
  node with `data-offset`, and the Live Preview item always (below a separator when there are items above it).
  Previews whose pages have no `data-offset` nodes (Mermaid, images, HTML) could not reach the item otherwise. The
  WebView's own menu stays off, a keyboard-triggered request is still ignored, and the menu is never empty. A
  save-only preview keeps the old rule: no node, no menu, and the request is not consumed.

## Mermaid files and Bicep (SWAP, done)
`MermaidPreview` and `BicepPreview` are SWAP previews: `build` is `built(...)` (`PreviewPage.built`, the frame the
assets, equal across texts, so a swap does not parse Mermaid's library again) and `load` delegates to `build`. Bicep's
`liveCost` is 55 ms + 10 ms per 1000 characters: its update is Mermaid drawing the graph (at most 200 nodes, about
2.5 ms each), not the Bicep characters, so the default's 90 ms per 1000 would block live from some 5000 characters. A
graph that throws is a `BuiltPage.problem` (the note page; the last graph stays). Mermaid's parse happens in the page,
so the invalid-text guard lives in `mermaid.js` rather than in `Preview.onProblem` (one `MermaidPreview` object serves
all views, and `onProblem` has no hook for a page's async result): `mermaid.js` parses a swapped diagram before drawing
it and, if the parse fails while a drawing of an earlier text stands, puts the earlier body back and calls the new
`sluideBridge.problem(message)` (`PageBridge`), which the view shows as the notice and answers by taking `shownText` back
(`LastValidPage.keptInPage`, with `UpdateRollback` remembering the text before each in-place update; `blank()` clears it,
so a stop or wipe keeps no text). The guard acts only while the failed diagram is still in the body: a newer swap that
replaced it has its own draw. Known edges: the view treats the text before the last swap as the page that is drawn, so
when a valid T1 and an invalid T2 are both swapped before T1 is drawn, the page returns to the last drawn page (T0)
while `shownText` goes back to T1; the notice still names the invalid text. Engine gap: a SWAP update is measured to the
end of the synchronous swap, not of the drawing that follows (the draw is async), so the budget's measured value
under-reports Mermaid and Bicep after the first update; the estimate gates the first only.
`sluide.swap` remembers the scroll position and `sluide.restoreScroll()` puts it back after the redraw. A failed diagram
carries the class `error` on the drawn element itself; fine under SWAP, an attribute would be needed under MORPH.

## PlantUML and the workflow graph (done)
Both are LOAD previews and report through `onProblem`. `PlantUmlPreview` keeps the last page without a failed diagram
when a rendering has one (a syntax error, also one of several diagrams: the first failure's message with its line) and
reports it; a file opened with a failure shows the error page, no notice. It asks `DiagramRenders.getNewest`, which
cancels the pending requests of other texts: `PlantUml`'s queue skips a cancelled job when its thread takes it (a
running one finishes and is dropped), so one update per second does not pile up renders of a slow diagram.
`DiagramRenders.get` (Markdown's fences, several keys per page) cancels nothing; `detach` cancels what is pending. A
`@start…` line without its `@end…` line also keeps the valid page and is reported. The export of any text that kept the
valid page (a failed diagram, also a timeout, or a `@start` without `@end`) writes that page, not the invalid text.
`WorkflowPreview` returns no page while a graph shows and a new text is parsed, and keeps the graph when the parser fails twice on the workflow itself,
reporting the failure (a referenced file's failure and a Fetch References drawing keep their old path: a graph or note
shown once, parsed again; export and boxes act on the graph shown); the first parse of a view and a view without a graph
keep the note.

## HTML (done)
The HTML preview is a LOAD preview (one `HtmlPreview` per view). Its `load` puts the text into the preview server as
an in-memory override of exactly that page (keyed by its real path) and loads the same URL; the server answers with it
only after all its checks (ADR 0018). The override is dropped by `detach`. A preview that offers scripts is not followed
while the view's Scripts toggle is on (`LiveUpdates`: scripts would run again on each update): it updates on save only,
and the toggle itself renders the saved or the current text.

## Consequences
- Every preview that builds pages has them built off the FX thread, also on save: a slow renderer no longer blocks
  typing. The page load itself still runs on the FX thread; the budget keeps large files to save-only.
- The budget's estimates were measured on Linux with software rendering; macOS differs. The measured time of the
  last update corrects them after the first live update, but not for LOAD previews (never measured) nor for a view
  whose estimate blocks it before any update was measured: those keep the estimate.
- Tests that do not turn the view's switch on keep the old behaviour; tests of live updates use `FakeLivePreview`
  (editor-preview's test fixtures) with short delays.
- Listed in [../index.md](../index.md).
