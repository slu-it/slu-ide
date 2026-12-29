# Previews

**Modules:** `editor-preview` (`modules/editors/editor-preview`, package `dev.sluide.editors.preview`) — the preview
base: `PreviewFileViewer` / `PreviewFileView` (shared with the [Markdown preview](markdown-preview.md)), the page frame,
zoom, folds, exports; one viewer per format on top of it (the JSON and YAML previews are in
`json-yaml-editor`, `modules/editors/json-yaml-editor`, package `dev.sluide.editors.jsonyaml`; the XML preview in
`xml-editor`, package `dev.sluide.editors.xml`; PEM in `pem-editor`, `dev.sluide.editors.pem`; the CSV and cookie-jar
tables in `table-editor`, `dev.sluide.editors.table`; the HTML preview in `html-editor`, package
`dev.sluide.editors.html`; the SVG preview and the image viewer in `image-editor`, package `dev.sluide.editors.image`;
Markdown and MDX in `markdown-editor`, package `dev.sluide.editors.markdown`; the Mermaid viewer in `mermaid-editor`, package `dev.sluide.editors.mermaid`, on the library `mermaid-rendering`,
package `dev.sluide.editors.mermaidrendering`, which also draws the Bicep and workflow graphs; the Bicep viewers in
`bicep-editor`, package `dev.sluide.editors.bicep`, and the workflow viewer in `github-actions-editor`, package
`dev.sluide.editors.githubactions`; all in `modules/editors/`); decisions in
[ADR 0016](../adr/0016-markdown-preview.md), [ADR 0017](../adr/0017-webview-previews.md),
[ADR 0018](../adr/0018-html-preview-server.md), [ADR 0033](../adr/0033-zooming-images-and-diagrams.md),
[ADR 0083](../adr/0083-zooming-document-previews.md) and
[ADR 0064](../adr/0064-json-preview.md), [ADR 0065](../adr/0065-xml-preview.md) and
[ADR 0079](../adr/0079-yaml-preview.md)

Every preview shows the highlighted source beside the rendered file in a `WebView`, with a toolbar for **Source**,
**Split** and **Preview**. The source can be edited; the preview shows the saved text and updates when the file is
saved or changes on disk, or follows the unsaved text while live preview is on ("Live updates" below); links open in
the system browser or a Thoreau tab and never navigate the preview (`FileViewHost`, [file-viewers.md](file-viewers.md)).

A file an agent opens over Thoreau MCP opens source-only (`PreviewFileViewer.openSourceOnly`, ADR 0220): in **Source**,
whatever the preview's own first mode, and nothing is rendered, not even off screen, so the page loads nothing the file
references (remote images, styles, frames) until the user switches to Split or Preview, or exports it (an export that
embeds remote images fetches them, as a click of the user's). From then on it is a preview like any other.

Characters outside the BMP (emoji) display in every preview: pages load through `loadPage`, see
[ADR 0190](../adr/0190-pages-reach-webkit-with-astral-chars-escaped.md).

JSON, XML and YAML files have a formatted, foldable preview ([JSON](json-preview.md), [XML](xml-preview.md),
[YAML](yaml-preview.md)).

## Live updates (`LivePreview`, `Preview.liveUpdate`)
The user's side of this, the Live Preview toggle and its menu item, is in [live-preview.md](live-preview.md).
[ADR 0209](../adr/0209-live-preview.md). While live preview is on (`PreviewFileView.liveEnabled`: the window's
`LivePreview` switch once the view's host has it, else the view's own switch, off) and the preview side shows (Split,
Preview), a preview with a `liveUpdate` follows the editor's unsaved text: once typing pauses for the debounce
(max(1 s, 4 × the expected update); each edit starts the pause again) the view renders `source.text`. Source mode
renders nothing while typing; switching to Split or Preview, turning live preview on and showing a stopped page again
render the current text at once; turning it off renders the saved text.

How the page changes is the preview's `liveUpdate` (null: on save only): MORPH, SWAP and RELOAD previews build the page
(`Preview.prepare` on the FX thread, then `Preview.build` on the shared `preview-build` thread, then the page is loaded
on the FX thread), also on save; the newest text wins, an older build is skipped or dropped, and a build that throws
stops the preview with its message. LOAD previews get their own `load` with the editor's text.

MORPH and SWAP previews update the shown page in place (`InPlaceUpdates`) while it is the view's own, loaded page and
the new page's `frame` equals the one loaded last; otherwise (another frame, a stopped or foreign page, the first page)
the page is loaded whole. MORPH hands the new body to `sluide.morph(body)`, which pairs the body's children by position:
equal ones stay untouched (the selection in them stays), ones of the same kind get the new attributes and are diffed
further, others are replaced; a `<details>` keeps its open state (the user's fold) and a drawing an owner's script made
(an element marked `data-drawn` with its source) stays while the new element's source (`data-source`, else its text)
is the same, taking the new element's attributes (removing none, so the drawing's own stay), and is otherwise replaced
whole. SWAP hands it to `sluide.swap(body)`, which replaces the body's content.
The body goes to the page as a Java argument (`JSObject.call`), never as script text; it is prepared as `loadPage`
prepares a page (`prepareBody`: emoji in spans, astral chars as references), so a morph keeps the nodes a whole load
would make. Inline scripts of the new body do not run (a whole load would run them; previews' bodies are sanitised and
hold none); event handler attributes would run as on a whole load. The body element, the frame's scripts, the
window and its state stay, so the scroll position and the theme stay; the view does by hand what a load's end does for
the page: the scroll sync in Split, `sluide.applyZoom()` on zooming pages and the highlight mirror's marks; it does not
set the view's `loading` (no load event follows). A page that arrives while a whole load runs waits for it to end and
then shows (in place, or whole if its frame differs); a newer page replaces a waiting one; a stop, dispose and wipe
drop it. A page whose `sluide.morph` or `sluide.swap` throws is loaded whole.

A text that does not parse (`BuiltPage.problem`; a LOAD preview reports it through `Preview.onProblem`) keeps the last
valid page with "Showing the last valid text — <message>" above it (not focusable), gone with the next valid text. A
view that shows no valid page yet shows the parser's error page instead, without the notice.

Each view keeps a budget (`LiveBudget`): the expected update is the measured time of its last live update (build start
to page loaded, or to the end of the morph or swap call, which lays the page out before it returns; a page that waited
for a load is not measured), else an estimate by mechanism (`Preview.liveCost`: MORPH 25 ms + 0.3 ms per 1000 characters, SWAP
55 ms + 90 ms, RELOAD and LOAD 20 ms + 2.5 ms; LOAD previews are never measured). Over 500 ms the view goes save-only
(`liveBlocked`) until its text is under 80 % of the length that was too slow.

`shownText` is the text the shown page was built from, set once a whole load succeeded or an in-place update is done
(while a page loads, the old one still shows); for LOAD and save-only previews it is the text given to `load`, the best
guess, as their page may come later (PlantUML's); `pageIsCurrent()` is whether it is the editor's text; the
double-click jump and Read Aloud's highlight use the page's offsets only while it is current, Copy Formatted and the
exports take the shown text. Dispose, a stopped page and `wipe()` drop pending builds; `wipe()` also scrubs the parser caches
of the FX and the build thread.

## Items from editor extensions
Items that the window's code editor extensions add to a preview's source (`CodeEditor.toolbarItems`, e.g. Read Aloud)
show in every preview's toolbar, on the left after the preview's own controls, in every mode, Source included. The tab
marker shows the source's activity (`PreviewFileView.activity`). Before all of these comes the Soft Wrap toggle, hidden
in Preview mode ([soft-wrap.md](soft-wrap.md)).

Right-clicking a node of the page that records its offset in the source text (`data-offset`: only the JSON and YAML
trees do) opens a JavaFX menu of the items the source editor's extensions add for it
(`ExtensibleCodeEditor.addPreviewMenuItems`, asked with the offset; `PreviewContextMenu`); without items, or off a
node, no menu opens (a live preview's menu always opens, with the Live Preview item, ADR 0209). The JSON and YAML
previews get Copy JSON/YAML Path there ([json-yaml-paths.md](json-yaml-paths.md)).

## Folding (`FoldControls`)
Previews with foldable sections (JSON, XML, YAML: [json-preview.md](json-preview.md),
[xml-preview.md](xml-preview.md), [yaml-preview.md](yaml-preview.md)) have **Collapse All** and **Expand All** buttons on the left of the toolbar, only while the preview shows, not in
Source. They close or open every section of the page; the page's folds are kept when the file is saved or changes
on disk.

## Copy Formatted (`CopyFormattedControls`)
Previews that `copiesFormatted` (JSON, XML, YAML) have a **Copy Formatted** button right after the fold buttons, only while
the preview shows. It puts the formatted plain text of the text the preview shows (the saved file unless live preview showed unsaved
text) on the clipboard (`Preview.formatted`) and shows
"Copied" beside the button for 3 seconds; on a parse error or an empty file nothing is copied and "Not copied: <reason>"
shows instead. What the text contains: [json-preview.md](json-preview.md), [xml-preview.md](xml-preview.md),
[yaml-preview.md](yaml-preview.md).

## Toggles (`Preview.toggles`)
A preview can add non-focusable toggle buttons (`PreviewToggle`: label, tooltip, a `BooleanProperty`) to the left of the
toolbar, after its other controls (the fold buttons and Copy Formatted) and before the editor extensions' items, only
while the preview shows.
The preview observes the property and renders again (`attach`'s rerender) when it changes; a toggle belongs to the view,
so the preview is created per view. The YAML preview's **Resolved** is the first ([yaml-preview.md](yaml-preview.md)).

## Live Preview toggle
For a preview with a `liveUpdate`, the first toolbar group holds an icon-only, non-focusable Live Preview toggle after
the preview's own toggles and before Export, only while the preview shows; the page's context menu has a Live Preview
check item below the extensions' items (it shows wherever the page is clicked). Both are on the one switch
([live-preview.md](live-preview.md)). `PreviewToolbar` builds the toggle from the view's `LiveUpdates`,
`PreviewContextMenu` the item from the view's `liveEnabled`.

## Double-click to the source (`Preview.jumpsToSource`)
A preview whose page carries the offsets (`data-o` runs) and lines (`data-line` blocks) of the source it shows (the
Markdown preview) sets `jumpsToSource`: a primary double-click (not other buttons or counts) on the page (the JavaFX
`MouseEvent` with click count 2) asks the page what the point is (`sluide.sourceAt`, in every page's script; it knows
nothing on a link, which is the user's to follow): `{o, line}`, `o` the source offset of the character (the `data-o`
run under the point plus the index in it, `TextMarks`' `offsetAt`) and `line` the `data-line` of the block around it.
The view then does what `showPosition` does: Preview turns into Split, the source's caret goes there, scrolled into
view, and the source gets the focus. `o` is used only while the page shows the editor's text (`pageIsCurrent`: no
unsaved changes, or live preview showed them); otherwise, and without a run (an image, a table border), the caret goes to the start of the block's
line (`PreviewSourceJump`). Without either, nothing happens. Other previews do nothing on a double-click. A
double-click on a task box (a checkbox in a list item) does not jump: `sluide.sourceAt` knows nothing there, and the
two clicks flip the box twice ("Task boxes" below).

## Task boxes (`Preview.taskBox`)
[ADR 0214](../adr/0214-clickable-task-boxes.md). A plain click of any click count on a task box in the page (a
`disabled` checkbox that is the first content of its list item, or of the item's first paragraph; an enabled one, or
one after text, is the file's own HTML and does nothing) flips the box in the source, for previews that set
`Preview.togglesTasks` and implement `Preview.taskBox(text, line)` (Markdown and AsciiDoc); other previews' pages are
not asked. The page names the `data-line` of the own list item of the box (-1 if it has none; `sluide.taskBoxAt`, in
every page's script); the preview says, on the parsed source, whether a task item starts on that line and where its
box is (`TaskBox`: the `[`, after the `]`, checked or not). The
character inside the brackets becomes a space if the box is checked, else `x` (`PreviewTaskToggle`,
`taskToggleEdit`). Plain: the primary button, no modifier held, not moved since the press (a drag) and no popup
trigger at the press (the context-menu gesture); anything else is left alone. The press of such a click is kept from
WebKit, whose page would otherwise take the keyboard focus on it; a press anywhere else focuses the page as before. The
click is consumed, which keeps the other JavaFX handlers off it; the boxes are `disabled` inputs, so the page never
flips them itself. A quick double-click flips the box twice.

The edit is like typing: one undo step, unsaved, never saved (`CodeEditor.applyEditsInPlace`). The mode, the focus,
the caret, the selection and the source's scroll position stay as they were, also with the caret out of view. A click
toggles only while the page shows the editor's text (`pageIsCurrent`) and the source takes the edit: with live preview
off and unsaved edits, or while the page has not caught up with typing, it does nothing. A view that follows the text
updates its page at once after a flip, without the debounce; the page's box changes only with the rebuilt page.

The boxes keep their look (disabled checkboxes); on the pages of a preview that sets `Preview.togglesTasks`, the view
sets the body class `task-boxes` and the boxes show a pointer (`preview.css`). CSS cannot see text: a disabled box
after text in its item (no task box, a click does nothing) shows the pointer too. Ideas for later:
[preview-task-boxes-later.md](../ideas/preview-task-boxes-later.md).

## Files dropped onto the view
`PreviewFileView.fileDrop` hands a drag to the source's `CodeEditor.fileDrop` (so the editor's drop handlers get the
offset and the insertion caret shows), which takes it only over the visible text: over the preview side, and in
Preview mode, `dragOver` and `drop` are `false` and the caret is hidden. So is it over the open table of contents,
which floats over the text (`PreviewFileDrop`).

## Zooming (`ZoomControls`)
Every preview zooms. Images, SVG files, Mermaid files, PlantUML files (all their diagrams as one), Bicep resource
graphs and workflow graphs zoom the image or diagram in the page, and can fit it; every other preview (Markdown,
HTML, JSON, XML, YAML, CSV/TSV, cookie jars, notebooks, PEM) zooms as a document: the whole page scales and reflows,
as in a browser (see
[Zooming documents](#zooming-documents)). The rest of this section is about images and diagrams.
- **Toolbar** (on the left; in previews only while the preview shows, not in Source): zoom out, the scale in percent,
  zoom in, **100%** and **Fit** (selected while fitted). Tooltips name the shortcuts.
- **Keys** (while the preview or its zoom controls have the focus, never in the source beside it; the zoom buttons and
  the Source / Split / Preview toggles never take the focus): Shortcut + `+` (also `=` and numpad `+`) zooms in,
  Shortcut + `-` zooms out, Shortcut + `0` shows 100%, Shortcut + `9` fits.
- **Focus** ([ADR 0050](../adr/0050-focus-when-a-file-tab-is-shown.md)): when its tab is opened or chosen, an
  image, a preview shown alone (SVG, notebook, PEM) or a zooming preview in Split (Mermaid, PlantUML, Bicep) focuses
  its web view, so the keys work at once; typing in the source beside a diagram needs a click there. Other previews in Split
  (Markdown, HTML, CSV, JSON, XML, YAML) and previews in Source (Bicep by default) focus their source. Renaming or moving an
  image to a name of the same type keeps its view and the focus; to another type (e.g. png to jpg) the tab gets a new
  view, which
  takes the focus if the old view had it (a rename in the file tree leaves it there). The zoom percentage has a fixed
  width (that of "1600%"), so the buttons beside it do not move.
- Zoom in and out go to the next of 10, 25, 33, 50, 67, 75, 100, 125, 150, 200, 300, 400, 600, 800, 1200, 1600%,
  keeping the middle of the view in place. **Shortcut+wheel** and **pinching** on a trackpad zoom smoothly around the
  pointer. Zooming stays within 10%–1600%.
- **Fit** shrinks the image or diagram until all of it shows, and never enlarges it: a small one shows at 100%, a huge
  one below 10% (zooming out from there keeps that scale). While fitted it follows the size of the view. Every view
  opens fitted.
- A **click** (on an image's page anywhere, on a diagram's page on the diagram) goes from fitted to 100% (at the
  pointer) and from any other scale back to fit; the pointer is a magnifier with + while fitted, with − otherwise.
  A box of a diagram that links to its source (the workflow graph's, `data-node-links`) opens it instead of zooming
  ([github-actions-graph.md](github-actions-graph.md#going-to-the-source)).
- The zoom (fitted or the scale) is kept when the file is saved, changes on disk or the theme changes.
- A zoomed image or diagram scrolls to every edge.

### Zooming documents
- **Toolbar** (on the right, after the preview's own buttons and before Source / Split / Preview, only while the
  preview shows): zoom out, the scale in percent, zoom in and **100%**; no Fit. The left of the toolbar keeps the
  preview's own buttons. In a narrow view the controls become one **"100% ▾"** menu (it shows the level): Zoom In,
  Zoom Out, Actual size and the levels 50, 67, 75, 125, 150 and 200%. It does what the buttons do, takes no focus and
  has no keys of its own ([ADR 0207](../adr/0207-toolbar-groups.md)).
- **Keys, wheel and pinch** as for images (while the preview or its zoom controls have the focus, never in the source
  beside it): Shortcut + `+` (also `=` and numpad `+`), Shortcut + `-`, Shortcut + `0`; Shortcut + `9` does nothing.
  **Shortcut+wheel** and **pinching** zoom without keeping the point under the pointer in place.
- Same steps and range as images (10%–1600%); a view opens at 100%.
- The zoom belongs to the view: it is kept when the file is saved, changes on disk or the theme changes (HTML pages
  with their scripts off too), and not stored when the tab closes. Side by side, a preview that scrolls with its
  source (Markdown, JSON, XML, YAML, CSV/TSV, cookie jars) lines up with the source's top line again after a zoom.

## HTML (`.html`, `.htm`, `.xhtml`) — `HtmlFileViewer`
- Module `html-editor` (`dev.sluide.editors.html`).
- The page is served by a local server (`PreviewServer`, on `127.0.0.1`) with the files of its project, so its
  relative styles, images and scripts work, also those above its folder (`../css`, as on Javadoc pages). It keeps the
  author's styles in every theme. Source is highlighted as HTML.
- **What the page can reach:** the project folder's files, without hidden files and folders (`.git`, `.env`), and
  nothing outside it, not even through symbolic links. A file the project folder does not serve (outside it, opened
  without a project, in a hidden folder such as `.github`, or behind a symbolic link leading out) gets the folder it
  really is in instead; for a file in the home folder that is the whole home folder, which the warning names.
- **Scripts:** off by default. The **Scripts** toggle in the toolbar runs them for this tab (the page reloads), after
  a warning: its scripts can read those files and send them to the web. Every newly opened tab starts with scripts
  off again.
- **Synchronous requests:** with **Scripts** on, a page's synchronous `XMLHttpRequest` can freeze the preview for
  good, and stop the timers (meta refreshes, animations) of every web view in Thoreau with it: a JavaFX 27 bug in
  `HTTP2Loader.waitForRequestToComplete`, which misses an answer that comes before it waits, as the local server's
  often do. Asynchronous requests and `fetch` are not affected; this known limitation has no banner.
- **Live:** while live preview is on ([live-preview.md](live-preview.md)) the page shows the editor's unsaved text:
  each update loads the page's same URL again, and the server answers it from memory with that text (UTF-8, the type
  and headers of the file) instead of the file. Only that page is replaced: its styles, images and scripts come from
  disk, so unsaved changes of other tabs' CSS or JS are not used; an HTML page of another tab (in an iframe) shows
  that tab's last loaded text. A page not saved to disk yet has no URL and is
  refused as before. While **Scripts** is on the page updates on save only, as its scripts would run on every
  keystroke; turning Scripts on shows the saved text, off the current one (the Live Preview toggle stays visible, as
  the switch is user-wide). Two tabs of the same file: the last load wins. The text is dropped when the tab closes.
- **Emoji:** the served file is shown as it is, and JavaFX's web view mis-draws emoji in it (on macOS the text after
  one can vanish). When the file's text has an emoji, a banner above the page names this known limitation; it goes
  when the last emoji is removed and the preview renders again; emoji written as character references
  (`&#x1F680;`) do not show it, as the text has none
  ([ADR 0190](../adr/0190-pages-reach-webkit-with-astral-chars-escaped.md),
  [idea](../ideas/html-preview-emoji.md)).
- **Navigation:** a page other than the file itself never shows. Within 2 seconds after a mouse press, a key press
  or a drop onto the preview (a link, a submitted form, a dropped file), the target opens elsewhere — web pages in the
  system browser, files in a tab — and the file is shown again; links to other files open them in a tab, also links
  climbing out of the served folder. The input counts once, for the first navigation after it, but any of it does:
  a click only meant to focus the preview lets a page's own navigation in the next 2 seconds open its target.
  Without such input (a meta refresh, a script setting `location` or reloading the page, a client-side router
  changing the address) the preview stops with a notice and **Show the page again**; a change of the file on disk
  shows it again too. So a page can neither open things on its own nor reload in a loop. Anchors (`#part`) stay.
- The server answers a folder's URL (`docs/`; `docs` is redirected there) with its `index.html`, as web servers do,
  e.g. for frames and scripts; a folder without one is not found, and folders are never listed. A clicked link to a
  folder opens nothing, since no tab shows a folder.
- If the server cannot start, the preview says so instead of staying blank.
- Even with scripts off, the page loads what it references, including remote images, styles and frames.
- Text selected inside an `<embed>`, or inside a frame or `<object>` that shows a page of another site, cannot be copied
  with the keyboard: it does not say that something is selected, and copying without a selection could end Thoreau. Nor
  can a selection with neither text nor an image, such as a canvas alone
  (`CopyKeys.kt`, [ADR 0017](../adr/0017-webview-previews.md)).
- On a change on disk the page reloads at its scroll position. Changes to the files it uses (CSS, images) show on the
  next reload.

## SVG (`.svg`) — `SvgFileViewer`
- Module `image-editor` (`dev.sluide.editors.image`).
- Opens in **Preview**: the image on a checkered background (transparency shows; light or dark with the theme),
  fitted to the view and zoomable (see above). Source is highlighted as XML.
- The SVG is shown as an `<img>` (`data:` URI), so its scripts never run.
- Live ([live-preview.md](live-preview.md)): the page is built off the FX thread and loaded whole. Text that is not
  well-formed XML (a half-typed SVG) keeps the last page and shows the parser's message with its line and column;
  the check parses with DTDs and external entities off and a depth limit (`SvgSyntax`, set up like xml-editor's
  parser, which image-editor may not depend on) and is namespace aware like WebKit: an unbound prefix or a repeated
  attribute is reported as a sentence.
- **Export** (last in the toolbar's first group, in every mode) writes the SVG as a PNG at 100 %, 200 % or 300 % beside it:
  [svg-png-export.md](svg-png-export.md).

## Images (png, jpg/jpeg, gif, webp, bmp, ico) — `ImageFileViewer`
- Module `image-editor` (`dev.sluide.editors.image`).
- Image files up to 50 MB open although they are binary: the image on the same checkered page as SVG, with the zoom
  controls above (see above) and its pixel size and file size below. No source side; a changed file is shown again,
  at the same zoom.
- The whole file is read and encoded into the page (base64, a third larger) on the JavaFX thread, when it opens and
  on every change: a large image holds up the UI for a moment.
- The header is checked before every render, also on a reload (ADR 0175): an image over 40 megapixels (100 for a
  baseline JPEG; all frames of a GIF or WebP, all entries of an ICO together) or with an unreadable header is not
  rendered. A centred, muted message gives its size and the cap, or says it could not be read; the status line keeps
  the size, the zoom controls are disabled, and a reload to a fitting image shows it again. No "show anyway".
- Modified images open normally, never as a diff.

## CSV and TSV (`.csv`, `.tsv`) — `CsvFileViewer`
- A table beside the plain text. A "First row is header" checkbox above it starts with a guess (ADR 0072): columns
  of numbers or dates below a first row of another type count for a header, columns whose first cell has the same
  type count against; a tie or a text-only file means a header. With a header, the first row gives the labels and
  is left out of sorting and search; without one, the labels are A, B, …, Z, AA and the first row is data.
- Click a label to sort by it, again for descending, a third time back to file order (numbers as numbers, empty
  cells last). Labels and search fields stay at the top; side by side, the table scrolls with the source.
- Under each label is a search field: text matches cells containing it, ignoring case; `>100`, `>=5`, `<0`, `<=5`,
  `=3` and `10..20` (inclusive) compare numbers (negatives allowed; with `;` files in decimal-comma form), where
  cells that are not numbers (also dates like `01.02.2024`) never match. All filled fields must match; the bar then
  shows "n of m rows".
- Sort, searches and the header choice survive saves (the page is rendered again); the header choice only once the
  checkbox was clicked, otherwise each render guesses again.
- Parsing follows RFC 4180: quoted fields with delimiters, line breaks and `""`. The delimiter is a tab for `.tsv`;
  for `.csv` a comma, or `;` if the first line has more of those — then numbers sort with decimal commas (`1.234,5`).
  Blank lines are skipped; short rows are padded; a leading byte order mark (Excel's "CSV UTF-8") is ignored.
  Scroll sync keeps working after sorting.
- Live: the table is built off the FX thread from the unsaved text and loaded whole; sort, searches and the header
  choice are read from the shown page first and survive each update. CSV has no invalid text. Updating in place
  would gain nothing: [csv-in-place.md](../ideas/csv-in-place.md).
- At most 10,000 rows below the first are shown, with a note saying how many there are (counting the first row as
  data when there is no header); search covers only those.

## Cookie jars (`.cookies`) — `CookiesFileViewer`
- IntelliJ's `http-client.cookies` (tab-separated) as a sortable, searchable table beside the text, like CSV: the
  first line `# domain path name value date` is always the header (no checkbox) without its `# ` and shows as a
  comment in the source. The table scrolls with the source; sort and searches survive saves and live updates.
- Quotes are part of the values (`"dark"` stays quoted; `CsvRenderer` with `quotes = false`).

## Jupyter notebooks (`.ipynb`) — `NotebookFileViewer`
- Module `modules/editors/notebook-editor` (package `dev.sluide.editors.notebook`, `NotebookRenderer`, `notebook.css`);
  it knows no Markdown or PlantUML code, only the `MarkdownRendering` SPI.
- Opens in **Preview**: the notebook as Jupyter shows it, with its stored outputs; Source shows the JSON. Nothing is
  run. No scroll sync (JSON lines do not match cells).
- Markdown cells render like Markdown files (math, diagrams, attached images; through `MarkdownRendering`, see
  [Page frame and page assets](#page-frame-and-page-assets)); PlantUML fences in them are drawn, their errors naming
  the cell and its line ([plantuml.md](plantuml.md#in-markdown-and-notebooks)). Code cells are
  highlighted in the notebook's language (`language_info`, else the kernel's, else Python) with `In [n]:`.
- Outputs, the richest form first: PNG/JPEG/SVG images, HTML (sanitised like Markdown, e.g. pandas tables), Markdown
  (rendered like a Markdown cell, Mermaid and PlantUML fences drawn, errors naming "Cell N output" and the line in the
  output), plain text; streams (stderr tinted), and errors with their traceback (ANSI colours removed).
- HTML outputs that sanitise to nothing (plotting libraries store mostly scripts) fall back to their plain text.
- A file that is no valid JSON, or not shaped like a notebook, shows "Not a valid notebook: …".
- Follows the unsaved text ([live-preview.md](live-preview.md), RELOAD: the page is built off the FX thread and
  loaded whole); while the text is no valid notebook, the last valid page stays with "Showing the last valid text —
  Not a valid notebook: …" above it.

## Mermaid (`.mmd`, `.mermaid`) — `MermaidFileViewer`
Module: `mermaid-editor` (`dev.sluide.editors.mermaid`: viewer, fence renderer, highlighter), drawing in `mermaid-rendering`
(`dev.sluide.editors.mermaidrendering`: `MermaidPreview`, `MermaidAssets`, the export drawer).
- Opens in **Split**: the highlighted source beside the diagram, drawn by the bundled Mermaid like ` ```mermaid `
  fences in Markdown ([markdown-preview.md](markdown-preview.md)): `securityLevel: 'strict'`, the light or dark
  Mermaid theme, drawn again when the theme changes. No scroll sync.
- The diagram is zoomable (see above): at first fitted, so at its actual size if it fits, else scaled down until it
  fits below the note above it. A theme change and a reload keep the zoom; the page scrolls when it is larger.
- A diagram that does not parse shows Mermaid's message under "Syntax error" (e.g. `Parse error on line …`, the line
  as Mermaid counts it, or an unknown diagram type) instead of the diagram. An empty file shows nothing.
- Live ([live-preview.md](live-preview.md), ADR 0209): a SWAP preview (`liveUpdate`, `build` = `MermaidPreview.built`),
  its frame the assets, so an edit replaces the body (`sluide.swap`) and `mermaid.js` draws the new, unmarked diagram
  without parsing the library again; the zoom stays and the scroll position is restored once the drawing is done
  (`sluide.restoreScroll`). A text Mermaid cannot parse keeps the last diagram (`mermaid.js` parses before it draws;
  see "Invalid text in a swap" below) and shows the notice "Showing the last valid text — <Mermaid's message>" until
  the text parses. A file that is invalid when it is opened (or after an invalid text that was shown) shows today's
  in-page error. Mermaid marks a failed diagram with the class `error` on the drawn element itself, harmless under SWAP.
- The source goes into the page as text only, never as HTML.
- Highlighting: the diagram type on its first line (after comments and front matter) and its direction (also
  `flowchart-elk`); statements (`subgraph`, `end`, `classDef`, `participant`, …) at the start of a line unless a
  shape or link follows; `%%` comments and `%%{init: …}%%` directives; the `---` lines around front matter as
  annotations; strings; links and arrows (`-->`, `-.->`, `-. text .->`, `==>`, `->>`, `-x`, `<|--`, `||--o{`, …) as
  operators; `|labels|` as strings. ` ```mermaid ` and ` ```mmd ` fences in Markdown sources are highlighted the same
  way (only ` ```mermaid ` is drawn). Shortcut+/ comments out with `%%`.
- Known gaps: statement words used as node names without a link on their line, and arrows inside node text, are
  styled anyway.

## PlantUML (`.puml`, `.plantuml`, `.pu`, `.iuml`) — `PlantUmlFileViewer`
- Opens in **Split**: the highlighted source beside the diagrams the bundled PlantUML draws in the background, every
  block stacked and zoomed as one, both colour variants in the page (a theme change draws nothing), errors with the
  file's line, a note when Graphviz is missing. Details: [plantuml.md](plantuml.md).

## Bicep resource graph (`.bicep`) — `BicepFileViewer`
Module: `bicep-editor` (`dev.sluide.editors.bicep`: viewers, graph, highlighter), drawn by `mermaid-rendering`.
- Opens in **Source** (highlighted, [file-viewers.md](file-viewers.md)); **Preview** or **Split** draws the saved
  file's resources and modules as a Mermaid `flowchart LR` (`BicepGraph`), shown like a Mermaid file: zoomable and
  fitted at first, drawn again on a theme change, Mermaid's message if it fails. No scroll sync.
- Live: a SWAP preview like a Mermaid file (`BicepPreview.built`); a graph that cannot be read (`BicepResourceGraph.of`
  throws) is a `problem`: the last graph stays with the notice, a freshly opened one shows the "could not be read" note;
  a file without resources is no problem (its note shows). `liveCost` is 55 ms + 10 ms per 1000 characters, not the
  default's 90: the swap's time is Mermaid drawing the graph (about 2.5 ms a node, at most 200 nodes), and a node takes
  some 250 characters of Bicep at least. The measured time of an update covers the build and the synchronous swap,
  not the asynchronous drawing after it, so the estimate gates the first update only (ADR 0209, engine gaps).
- Nodes: resources (symbol and the last segment of the type, without API version), modules (subroutine shape, symbol
  and path; a long path keeps its end), child resources nested in a body, `existing` ones dashed, loops marked
  "(loop)". Params, vars and outputs are not drawn.
- Edges go from a resource or module to each one its body uses (`dependsOn`, `storage.id`, `parent::child`, spreads
  `...x`), also through `var`s and chains of them. Only the edge to a parent (by nesting or `parent: x`) is labelled
  "parent". Comments and strings do not count, interpolations do.
- A child's body starts at its `{` (or the `[` of a loop), so `= if (…) {` children keep theirs. A short name is first
  a child of the enclosing resources (innermost first, up to 32 levels), then a top-level declaration; a child's
  name used outside its parent gives no edge. A body ends at the next top-level declaration (`assert`, `extends`, …
  too); a declaration keyword at column 0 also ends it and resets the bracket depth, so unbalanced brackets do not
  swallow the rest (an unindented nested resource counts as top-level).
- At most 200 nodes and 400 edges (Mermaid draws at most 500 edges and 50,000 characters), with a line above the
  diagram saying what was left out. A file without resources or modules shows "No resources or modules in this file."
- Labels keep only ASCII letters, digits, blanks and `_-./:@(),`; every other character becomes an entity code
  (`#35;`), so a name can neither leave its label nor start a Mermaid statement; ids are `r_<n>`, and
  `securityLevel: 'strict'` stays. Nodes are no links (no `click`).

## GitHub Actions workflows (`.github/workflows/*.yml`) — `WorkflowFileViewer`
Module: `github-actions-editor` (`dev.sluide.editors.githubactions`: viewer, preview, parser host, export), on the
foundation library `github-actions`, drawing in `mermaid-rendering`.
- Workflows open in **Source** and draw as a graph of triggers, jobs, steps and `needs`, parsed by GitHub's own
  parser: [github-actions-graph.md](github-actions-graph.md).
- While the graph shows, a **Fetch References** button sits before the Source / Split / Preview toggles (a preview's
  own toolbar button, `Preview.actions`): it fetches the actions and workflows the workflow uses from their
  repositories and draws them nested ([github-actions-graph.md](github-actions-graph.md#remote-uses)).

## PEM certificates and keys (`.pem`, `.crt`, `.cer`, `.key`) — `PemFileViewer`
- Opens only files with `-----BEGIN ` in their first 8 KiB: binary (DER) certificates are no text and are not
  opened, a `.key` without PEM text opens as plain text. BEGIN and END lines must be lines of their own.
- Opens in **Preview**: one section per block, in file order (`PemRenderer`), built off the FX thread and loaded whole
  while live preview is on (it has no invalid text). No scroll sync. The source is
  highlighted: BEGIN/END lines as keywords, headers such as `Proc-Type:` as properties.
- Certificates (`CERTIFICATE`, `TRUSTED CERTIFICATE`, `X509 CERTIFICATE`): subject and issuer (RFC 2253, the issuer
  marked self-signed when the certificate verifies with its own key), serial number, valid from and until (UTC),
  public key algorithm and size, signature algorithm, alternative names (types with byte values "(not shown)"), key
  usage, extended key usage, CA flag with path length, SHA-256 fingerprint. A badge: Valid, "Expires in N days"
  (within 30 days), Expired or Not yet valid. In chains, each one as "Certificate 1 of 2: example.com" (its common name).
- Keys show only their type and whether they are encrypted, never key material: PKCS #8 with algorithm and size,
  encrypted PKCS #8 with its scheme, OpenSSL's `RSA`/`EC`/`DSA PRIVATE KEY` encrypted as `Proc-Type` says with the
  cipher from `DEK-Info`, OpenSSH keys with key type and cipher, `PUBLIC KEY` with algorithm and size.
- Certificate requests: subject and public key (a minimal DER reader plus the JDK, no library). Other labels are
  "Not shown in detail"; a block that cannot be read shows its label and the error; a note counts BEGIN lines
  without an END line.
- All text is HTML-escaped. Styles in `pem/pem.css` (`pem-editor`), after `preview.css`, with `body.dark` rules.

## Page frame and page assets
Every page that a preview builds from a string (Markdown, notebooks, Mermaid, PlantUML, Bicep and workflow graphs)
gets its frame from `PreviewPage` ([ADR 0203](../adr/0203-editor-modules-per-file-type.md), "Page frame order"): the
the base's `preview.css`, then the stylesheets the page needs; the base's `preview.js` (which sets `window.sluide`),
then the script of `TextMarks` (Markdown files), then the scripts the page needs (which extend `window.sluide`), each
in a script element of its own, then their start calls (`sluide.renderDiagrams();`, `sluide.renderMath();`). The JSON,
YAML, XML, CSV, cookie jar, PEM and image pages keep their own frame (`HtmlPage`), with the same order.

What a page needs is a list of page assets (`PageAsset`: a classpath resource, stylesheet or script, and a start
call), each lying in its owner's package folder, so that `preview.css` and `preview.js` keep only what every page
needs:
- Mermaid (`MermaidAssets`, `mermaid-rendering`): `mermaid.css`, the bundled Mermaid and `mermaid.js` (draws the diagrams,
  again after a theme change, and marks the boxes that link to their source). Pages with a ` ```mermaid ` fence (the
  fence session's assets) and Mermaid file, Bicep and workflow graph pages load it; the workflow graph adds
  `workflow-graph.css` (in `github-actions-editor`).
- Math (`MathAssets`, `markdown-editor`): `math.css`, KaTeX's stylesheet (its woff fonts inlined as `data:` URIs) and script,
  and `math.js`; only pages with math (`.math`).
- PlantUML (`PlantUmlAssets`, `plantuml-editor`'s `preview` package): `plantuml.css`; pages with a PlantUML fence and
  PlantUML file pages.
- Tables (`table/csv-table.css`, `table/csv-table.js`, in `table-editor`), notebooks (`notebook/notebook.css`, in
  `notebook-editor`), PEM
  (`pem/pem.css`, in `pem-editor`),
  images (`image-page.css`, in `image-editor`); the workflow parser's page loads
  `vendor/workflow-parser/` (in `github-actions-editor`).

A page's fences decide what it loads: a view's `FenceSessions` remember which sessions wrote a placeholder for the
page last built, and only their assets load; an HTML export takes their stylesheets only. A `<pre class="mermaid">`
written as HTML in a Markdown file is therefore not drawn (it was before this change, as Mermaid loaded for any
`pre.mermaid`).

The zoom of a zoomable page (`preview.js`) is described by its owner on the page's body: `data-zoom-target` (what
zooms; none: the image), `data-zoom-parts` (its parts sized as one stack: a PlantUML file's images), `data-zoom-click`
(where a click switches between fitted and 100%; none: anywhere) and `data-zoom-fit="room"` (fitted into the room the
page leaves below a note, else into the window). `MermaidPreview` and `PlantUmlPage` set them.

A page whose images and diagrams can be maximized (`Preview.maximizesFigures`, not together with `zooms`; ADR 0219;
Markdown and AsciiDoc; for the user: [maximized-figures.md](maximized-figures.md)) loads `FigureAssets.all`
(`figures.css`, `figures.js`), which is what turns it on: the flag only declares it. Its *figures* are every `<img>`
(drawn from 48 px in width and height on, whatever the page zoom), and every block that describes itself by attributes,
so that the script knows no diagram language:
- `data-figure`: the selector of the drawing in the block (an `<img>` or `<svg>`; of several the first that is
  rendered, PlantUML's variant for the scheme). While there is none, the figure is *pending*;
- `data-figure-failed` (optional): the selector of the error; the figure *failed* if it matches the block itself or an
  element in it, even beside a drawing;
- `data-source` (optional): what identifies the figure across updates, else its first image's `src`, else its text.

`MermaidFences.insert` marks `pre.mermaid` (the drawing is `pre.mermaid > svg`: while Mermaid draws, its unfinished
`<svg>` is in a `<div>` of its own; a fence that does not parse keeps that `<div>` with Mermaid's error drawing,
`aria-roledescription="error"`), after the sanitiser, which knows neither attribute; `PlantUmlHtml.diagrams` marks
each diagram, each error box and the note in place of the diagrams ("Drawing the diagram…", no block), so that a fence
keeps its place among the figures while it is edited; `PlantUmlFences` gives those without an image a `data-source`.
The list has every figure in the document with its state (`FigureState`), the first of these that applies: hidden if
it is not rendered (a closed `<details>`), failed if its block shows an error, pending while there is no drawing or
the image is loading, failed if the image could not be loaded, hidden if a plain image is shown under 48 px in width
or height, else drawn; only a drawn one has the icon and content. The page answers `sluide.figures.list()` and
`sluide.figures.content(index)` (`PageFigures.kt`: `figures`, `figure`, and `followFigure`, which finds a figure again
after an update), and calls `sluideBridge.maximize(index)` for a click on the icon of the figure under the pointer and
`sluideBridge.figuresChanged()` when an image arrived, a `<details>` was opened or closed, the view's size or zoom
changed, or an owner's script says so: `mermaid.js` calls `sluide.figuresChanged()`, if the page has it, after each
drawing. An index is valid only within the FX turn that asked for the list. The content of an inline `<svg>` carries
the computed text and box styles of its labels, so that it lays out the same on a page without the document's
stylesheets (Asciidoctor's rule for `p` sizes Mermaid's labels). It is the same at any page zoom and width, unless the
drawing's own layout changes: lengths are rounded, and those of SVG text corrected
by the zoom, which WebKit's computed styles divide them by.

A click on the icon shows the figure in a `FigureView` over the document's web view, under the notice of a stopped
preview: a bar (`ZoomControls` with Fit, `FigureCopyControls` unless the content is confidential, a message; previous,
the place, next, Close) over a web view of its own. Its page is an empty frame (`figure-view.css`, `figure-view.js`)
that gets one figure at a time through `sluide.figureView.show`, which loads and measures an image first (in an empty
`<iframe>`, where an SVG with only a view box has that size, as in a copy), swaps it in and fits it or keeps zoom and
scroll position; no script or handler of a drawing runs there. Until a figure has loaded the one before it shows, and is
what is copied; a figure stepped to opens fitted even if it changes before that. A link in a drawing opens as the
document's do, with a middle click too, as does a link or file dropped onto the page (if the drag has its URL, as in the
document), and the view stays open. The rest of a double-click on the icon does nothing. `FigureView` knows no document;
`FigureLink`, the view's `figures`, connects the two: it opens the view, steps through the drawn figures, closes it, and
follows the document. `refresh()` (after a load, an update in place, a theme change, a return from Source, and on
`sluideBridge.figuresChanged`; calls less than 100 ms apart, `figureGathering`, count as one) finds the figure again
(`followed`): a drawn one is shown if its content differs, one that is not drawn keeps what shows, with a message if it
failed, and the view closes when it is gone, as it does on a jump of the table of contents in Preview mode, when the
preview stops, and when the file view is disposed or wiped. While it is open the document's zoom controls are disabled,
Tab does not reach the document's page, and `focus()` and `focusText()` of the view go to it where they would focus the
page.

Notebooks render their Markdown cells and Markdown outputs through the `MarkdownRendering` bean of the Markdown preview
(`CommonMarkRendering`): one `MarkdownSession` per view, which renders each piece of Markdown, draws the fences into the
whole page and names what the page loads (KaTeX with math, the fences' assets). Without the bean a Markdown cell or
output shows as its text. HTML outputs, like the HTML written in Markdown, go through the previews' sanitiser
(`PreviewHtml`), with or without the bean.

## Web kit for other modules

The `editor-preview` module's package (`dev.sluide.editors.preview`) offers two pieces for modules that show their
own WebView page (the `ebooks` reader uses them, with `loadPage`).

- `DocumentZoom(webView)`: the document zoom of the HTML and Markdown previews (ADR 0083). `node` is the toolbar group
  (zoom out, level, zoom in, 100%), which carries its own look (`zoom-controls.css` in editor-core), so the
  embedding view needs no stylesheet of the previews; `install()` adds Shortcut+Plus/Minus/0 and Shortcut+wheel or
  pinch on the web view.
- `TextMarks(engine)`: marks ranges of the page's text by offset, scrolls to an offset, and finds the offset at the top
  of the viewport or under a point. Calls do nothing (or answer null or false) until a page has loaded; `onUserScroll`
  is called for wheel, scroll keys, touch and scrollbar scrolling, not for `reveal` or `scrollToTop` (which puts the
  line of an offset at the top of the viewport; both register the scroll position they cause, so a wheel or key right
  after is still reported).

The page contract: every text run is `<span data-o="N">text</span>`, N being the offset of its first char in the flat
text of the page, and N rises in document order (the lookups are binary searches: a span out of order, e.g. text the
browser moves out of a table, marks the wrong text). A span covers `[N, N + text length)`; positions inside it are
clamped to it, so a span whose rendered text is shorter than the source range it stands for is marked up to its end. The page embeds `TextMarks.SCRIPT` in a
`<script>` element (it attaches `sluide.marks`, keeping an existing `window.sluide`). Marks are CSS Custom Highlights,
which this JavaFX WebView supports: the page styles `::highlight(mark-<name>)`, not `.mark-<name>`; marks of
different names may overlap. The WebKit here does not repaint a replaced or removed highlight by itself, so `mark` and
`clear` also repaint the spans the old and new range touch; code that changes highlights outside `TextMarks` must do
the same (see `docs/testing.md`, "WebView pages"). `TextMarks` takes the web view's zoom as a function
(`{ webView.zoom }`), so that `offsetAt` accepts web view coordinates. Scrolls caused by a zoom or a resize are not user scrolls.

The Markdown preview uses it too, with source offsets as N (gaps between runs are allowed), to show Read Aloud's
highlight ([markdown-preview.md](markdown-preview.md), [ADR 0166](../adr/0166-read-aloud-highlight-in-markdown-preview.md)).

Owners' scripts of preview pages (after `preview.js`, which sets `window.sluide`) can take part in in-place updates
(ADR 0209): `sluide.onUpdate(callback)` registers a callback (no arguments) that `sluide.morph` and `sluide.swap` call
once per update, after the new nodes are in and before the page is laid out, so that the script does its part for them
(typeset new math, draw new diagrams); one callback that throws does not keep the others from running. A script that
draws an element marks the drawing with `data-drawn="<source>"` (the element's `data-source`, else its text): a morph
then keeps it while the source stays the same, setting the new element's attributes on it (a block's `data-line`
moves on) and removing none (`data-drawn` and the drawing's own size stay). Such a script marks its drawn state with
attributes, never with a class on the drawn element (the new element's `class` replaces it). The users:
- `math.js` (markdown-editor) typesets only `.math` without `data-drawn` and marks each with its TeX, on load and in
  its `onUpdate` callback.
- `mermaid.js` (mermaid-rendering) marks each `pre.mermaid` with `data-drawn` as soon as its drawing is asked for (so
  a second update while a drawing runs does not ask again); its `onUpdate` callback draws only those without it,
  taking a drawing of the same source and colour scheme from a cache (up to 2 million characters of SVG) when that
  drawing is not in the page any more (its ids stay unique), else with Mermaid, and marks the linked
  nodes and applies the zoom for them. `sluide.renderDiagrams()` (load, scheme change) still draws all.
  A swap of a page with `data-errors` (Mermaid files, Bicep) is guarded ("Invalid text in a swap" below).
- `text-marks.js` builds its index of `data-o` spans again after each update (a morph can change only their offsets,
  which its mutation observer does not watch).

### Invalid text in a swap
Mermaid parses in the page, so a Mermaid or Bicep page finds out that the new text is invalid only after
`sluide.swap` replaced the body. `mermaid.js` keeps `lastGood`, the nodes of the body while it shows drawings of
`data-errors` diagrams without an error; in its `onUpdate` callback `mermaid.parse` runs before the drawing, and if it
rejects while `lastGood` exists, the drawing is skipped, the old nodes come back (`replaceChildren`), the zoom is applied
and the scroll restored, and `sluideBridge.problem(message)` tells the view (only while the failed diagram is still
the page's: a newer swap that replaced it has its own draw, and nothing is taken back or reported), which shows the notice
(`LastValidPage.reported`) and takes `shownText` back to the text before the update (`pageIsCurrent()` is then false).
The next build's `keeps` hides the notice before its swap, so a valid text clears it. Nothing is kept while the page
shows an error (a file opened invalid): its message shows in the page and no notice. The undrawn source can show for
the length of the parse before the old diagram returns (not measured). A `restoreScroll` after each draw puts
the scroll position back that the undrawn body had clamped.

## Public API of the preview base

Since P8 (ADR 0203) the base is the module `editor-preview`, package `dev.sluide.editors.preview` (the former
`dev.sluide.previews.preview` and the root files `TextMarks`, `DocumentZoom` and `WebPages`, in one flat package); what the
type modules use of it is public, not `internal`. It holds: `Preview` with `LiveUpdate`, `BuiltPage`, `LiveCost` and
`LivePreview` (ADR 0209; in the page `sluide.onUpdate` and `data-drawn`, "Web kit for other modules"), `PreviewMode`, `PreviewAction`,
`PreviewChoice`, `PreviewToggle`, `Formatted`, `ZoomControls` with `ZoomTarget` and `PageZoom`, `HtmlPage`,
`PreviewPage` with `PageAsset.text()`, `PreviewHtml`, `FoldState` and `appendFoldState`, `Heading`, `LinkTarget` and
`resolveLink`, `FileExport` and `writeReplacing`, `containsEmoji`, `runOffscreen` (an offscreen `WebEngine` page with given `PageAsset` libraries and a driver script defining
`sluideOffscreenRun()`, which reads `sluideOffscreen.input()` and reports with `sluideOffscreen.emit(text)`; blocking, with
a timeout, answers an `OffscreenRun` of the messages and a failure; used by the Markdown export's KaTeX and Mermaid
drawing), and the image export helpers `PngSize`,
`PngSizeDialog`, `SvgRasterizer`, `SvgMeasurer`, `WebViewSvgRasterizer`, `pngSuffix` and `imageTypes`.
`PreviewFileView` is public too, with the `TableOfContents`, `ExportControls`, `FoldControls` and `CopyFormattedControls` it exposes. `PreviewFileViewer` has a protected constructor, a public `sourceHighlighter` (as `CodeFileViewer`), a public
`comment`, a protected `matchesExtension` and a public open `newPreview`. `MermaidPreview` and `MermaidAssets` are in `mermaid-rendering`, public for the
Mermaid users in other modules.
