# Live preview

Previews follow what you type, not only what you saved. Design: [ADR 0209](../adr/0209-live-preview.md); how the
views build and load pages: [previews.md](previews.md).

## The switch
- One switch for the whole app, **on by default**. Toggling it in one preview changes every open preview in every
  window, and the choice is kept between runs (`~/.sluide/shared.json`, `"preview": {"live": false}`; only off is
  written).
- The **Live Preview** toggle is an icon-only button (a lightning flash) in the toolbar, after the preview's own
  toggles and before Export. It shows only while the preview side shows (Split, Preview, not Source) and only for a
  preview that can follow the text. The same switch is the **Live Preview** item in the context menu of the preview
  page, below the other items. There is no key binding.

## What updates and when
- While it is on and the preview shows, the preview shows your unsaved text once you pause typing (at least a second,
  longer for slow previews); switching to Split or Preview, or turning the switch on, shows the current text at once.
  Turning it off shows the saved text again. After a click on a task box the preview updates at once
  ([previews.md](previews.md#task-boxes-previewtaskbox), "Task boxes").
- HTML files follow too, their page served from memory with the unsaved text; their styles and scripts come from disk.
  While the tab's **Scripts** toggle is on an HTML preview updates on save only (the Live Preview toggle stays
  visible); turning Scripts off shows the current text.

## Which previews follow
JSON, YAML and XML files follow your text and update in place: the page is built in the background and only what
changed is replaced, so folds you left closed, the selection and the scroll position stay (YAML's Resolved page too).
Markdown follows it in place too: only the changed blocks of the page change, so the scroll position, a selection and
drawn formulas and diagrams whose source did not change stay; new formulas are typeset and new or changed Mermaid
diagrams drawn, and a PlantUML drawing shows once it is drawn. Scroll sync, double-click to source, the Read Aloud
highlight, the table of contents and Export follow the text the page shows.
AsciiDoc follows it in place the same way (only the changed blocks change), with scroll sync, the double-click to its
block's line and the table of contents ([asciidoc-preview.md](asciidoc-preview.md)).
Mermaid files and Bicep files follow your text too: the page's body is swapped in place (the 3.5 MB Mermaid library is
not loaded again) and the diagram drawn again, keeping the zoom and the scroll position; for Bicep the diagram is the
resource graph.
CSV and TSV, cookie jars, PEM and SVG files and Jupyter notebooks follow your text with their whole page built in the
background and loaded; CSV and cookie tables keep their sort and searches.

PlantUML diagrams and the GitHub Actions workflow graph follow too: the page stays until the new drawing or graph
is there, and a text that does not draw or parse keeps the last good one with the notice above it.

## Text that does not parse
The preview keeps the last valid page and shows "Showing the last valid text" with the parser's message above it,
until the text is valid again. JSON, YAML and XML that does not parse, an SVG that is not well-formed XML, a
notebook that is no valid notebook ("Not a valid notebook: …"), a Mermaid file that Mermaid cannot parse (its message,
e.g. "Parse error on line 2"), a Bicep graph that cannot be read, a PlantUML text with a syntax error and a workflow
whose parser fails are such texts; a Mermaid file that is invalid when it is opened shows Mermaid's message in the
page, as before; CSV, cookie jars, PEM and Markdown have none.

## Too large
When updating live gets too slow for a file (an update over half a second), the preview shows the saved text only. The
toggle then looks dimmed and its tooltip reads "Live Preview: too large for this file"; it stays clickable. Live
updates resume when the text is shorter than 80 % of that size.
