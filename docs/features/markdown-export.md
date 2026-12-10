# Markdown export

**Modules:** `markdown-editor`: `MarkdownHtmlExport`, `WebViewMathTypesetter` (KaTeX); `mermaid-rendering`: `WebViewDiagramDrawer` (Mermaid); `editor-preview`:
`HttpImageFetcher` (the image download, shared with the AsciiDoc export), `ExportControls` (toolbar of `PreviewFileView`), `runOffscreen` (the offscreen page both use).
Decision in [ADR 0058](../adr/0058-markdown-html-export.md).

- **Export → HTML** in the toolbar of the Markdown preview (in the toolbar's first group after
  Soft Wrap and the table of contents, in every mode) writes `<name>.html` next to `<name>.md` (or `<name>.markdown`). It exports the text
  the preview shows: with live preview on ([live-preview.md](live-preview.md)) the unsaved text, else the saved one. PDF is to follow in the same menu. Export is not created at all for
  confidential content (`FileContent.confidential`, e.g. a decrypted file shown in memory): it would write that content
  to disk.
- If `<name>.html` already exists, a dialog asks whether to replace it. Cancel is the default and writes nothing.
- The page looks like the preview: the same rendering, sanitising, code highlighting, math (KaTeX) and diagrams
  (Mermaid, PlantUML).
- **Self-contained:** styles and fonts are inlined, and images are embedded as `data:` URIs:
  - local images up to 10 MB;
  - remote `http(s)` images, downloaded at export time (`image/*`, or the file extension if the server sends no type; up
    to 10 MB each, 30 s timeout).

  If an image cannot be embedded, it keeps its `src`, and a dialog lists it after the export. Relative images still
  show while the HTML stays in the Markdown file's folder.
- **Math and diagrams are drawn during the export:** formulas are typeset by KaTeX and diagrams drawn by Mermaid in an
  offscreen web engine (math and diagrams each in a page of their own, through `runOffscreen`, loading only the library
  it needs), and the page holds the result (HTML and SVG), not the libraries. Each diagram is drawn in the
  light and the dark Mermaid theme; the page shows the one of the reader's scheme. A diagram is some tens of KB; a page
  with math carries KaTeX's stylesheet and fonts (about 430 KB). A diagram that cannot be drawn shows Mermaid's error in
  the page and is listed in the dialog after the export; math that cannot be typeset keeps its TeX source and is
  reported as well. Labels are measured with the IDE's fonts, so in a browser with other fonts a label may sit a little
  tight.
- **PlantUML fences** are drawn in-process by the bundled PlantUML, each waited for up to 20 s, and embedded in both
  colour variants as `data:` images, of which the page's colour scheme shows one. A fence that cannot be drawn shows
  its error box and is listed in the dialog after the export ("PlantUML diagram (line N) could not be drawn: …"):
  [plantuml.md](plantuml.md#in-markdown-and-notebooks).
- **Front matter:** exported as the same highlighted code block as in the preview (`<pre class="front-matter">`); a
  `<name>.css` can hide it with `.front-matter { display: none; }`.
- **Custom styles:** `<name>.css` next to the Markdown file is inlined after the built-in styles, so it overrides only
  what it sets. In the reader's dark scheme the body has the class `dark`, so dark rules use `body.dark …`.
- **Colour scheme:** the page follows the reader's light or dark setting (`prefers-color-scheme`), also when it changes,
  not the IDE's theme. A button at the top right switches between light and dark for as long as the page is open;
  a change of the system setting takes over again. The button is not printed. That script is the page's only one;
  without JavaScript the page is light and has no button.
- **Links** work as in any page in a browser. Anchors scroll within the page. Links to other Markdown files stay as
  written: they lead to the `.md` file, not to its export.
- Rendering, downloading and writing run in the background, and the button is disabled meanwhile. A successful export
  shows no dialog; the new file appears in the explorer. Failures to write are shown in a dialog.
