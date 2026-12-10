# AsciiDoc export

**Modules:** `asciidoc-editor`: `AsciidocHtmlExport`, `exportStyles` (`ExportStyles.kt`), `AsciidocBody` (the page parts it
shares with the preview); `editor-preview`: `ExportControls`, `HttpImageFetcher` and `embedRemoteImages`, `PreviewPage.standalone`.
Decision in [ADR 0210](../adr/0210-asciidoc-engine.md) ("The export"); the model is the
[Markdown export](markdown-export.md) ([ADR 0058](../adr/0058-markdown-html-export.md)).

- **Export → HTML** in the toolbar of the AsciiDoc preview writes `<name>.html` next to the `.adoc` file. An existing
  file is replaced only after the question "Replace X?", through a temporary file. The text exported is the shown one,
  saved or not. Content of an encrypted file (`.adoc.sluenc`) has no Export button (a rule of `ExportControls`).
- **The page** is self-contained, in Asciidoctor's own look (its default stylesheet, as the preview shows it, without
  remote `@import` or `url()`), **always light**: no dark variant, no theme button, and **no script at all**. Its title
  is the document title, else the file name.
- **Images**: local ones (up to 10 MiB, as in the preview) are embedded as `data:` URIs; remote `http(s)` ones are
  downloaded when exporting (10 MiB, 30 s, each address once, also when it failed). An image that cannot be embedded
  keeps its `src` and is listed as "Image not embedded: <src>". On Linux and macOS, `file:` addresses with a host
  are never read; on Windows they become UNC paths in the shared local-image embedding (`LinkTarget`), a known limit of
  that embedding, for the preview and the other exports too.
- **Diagrams**: PlantUML and Mermaid blocks are drawn (light) by the fence renderers, as Markdown's export draws fences;
  one that cannot be drawn is a problem line. The renderers draw a light and a dark variant; the export keeps only
  the light one (the dark `div.diagram-dark` and `img.plantuml-dark` are removed from the file) and centres a
  Mermaid diagram as the preview does (`asciidoc-export.css`). `[source,x]` listings are highlighted as in the preview.
- **Extra styles**, after the built-in ones and in this order: the document's `:stylesheet:` when it names a regular
  file inside the project (resolved like Asciidoctor: `stylesdir` if set, relative to the document's folder; set in the
  header or in an include), then `<name>.css` beside the file. Each is at most 5 MiB, its `@import` rules and plain remote
  `url()`s are cleaned out on a best-effort basis (`withoutRemote`), `</style` is escaped as in
  Markdown, and the same file is inlined once. The path is checked inside the project lexically before any lookup,
  then by real path; only regular files are read (a named pipe is refused). A `:stylesheet:` outside the project (a path out of it, an absolute
  path or a link to a file outside, a URL), missing, a folder or too big is listed as "Stylesheet not inlined: X".
  `name.css` beside the file is the user's own and is not confined to the project.
- **Includes** resolve in the project root of the preview's last build, as in the page the user sees; an include
  outside it is refused and shows as Asciidoctor's warning.
- **Problems**: after the export a dialog lists the image, diagram and stylesheet lines and Asciidoctor's own warnings as
  `Line N: message` (N 1-based; without a line, the message alone). A clean export shows no dialog.
- It runs on the export thread; the engine is started if needed (a failure to start is reported as the export's
  failure: "Asciidoctor could not start").
- Known limits: the cleaning of the styles is not a CSS parser: obfuscated references can still load remote files in
  a browser, for example CSS escapes such as `url(\68ttps://…)`, `image-set("https://…")` and an escaped
  `@\69mport`; an image that could not be downloaded keeps its remote `src` (and is listed), so the page then
  references it; STEM formulas stay source text (as in the preview); a diagram block's title is lost (ADR 0210); a
  `:stylesheet:` URL is never fetched; the page has no table of contents navigation beyond what `:toc:` renders.
