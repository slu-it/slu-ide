# JSON preview

**Module:** `json-yaml-editor` (`dev.sluide.editors.jsonyaml.json`) — `JsonFileViewer` and `JsonPreview` /
`JsonRenderer` in the shared `PreviewFileView` of `editor-preview` ([previews.md](previews.md)); decision in
[ADR 0064](../adr/0064-json-preview.md)

JSON files show their highlighted source with a formatted, foldable view beside it.

- **Files:** `.json`, `.jsonc`, `.geojson`, `.tfstate`, `.babelrc`, `.jshintrc` and Pipenv's `Pipfile.lock`. The HTTP client's environment files
  (`http-client.env.json`, `http-client.private.env.json`) keep their [visual editor](http-client-env-editor.md),
  notebooks (`.ipynb`) their [rendered view](previews.md).
- **Live checks:** the source shows errors and warnings as you type ([json-yaml-checks.md](json-yaml-checks.md));
  an invalid save while a valid page shows keeps that page with a notice; only a file opened invalid shows the
  preview's own error.
- **Modes:** the toolbar's **Source**, **Split** and **Preview**. A file opens in **Split**, with the focus in the source
  so it can be edited at once ([ADR 0050](../adr/0050-focus-when-a-file-tab-is-shown.md)); Source hides the formatted
  view, Preview shows it alone.
- **Zoom:** the formatted view zooms as a document: [previews.md](previews.md#zooming-documents).
- **What it shows:** the JSON indented, one member or element per line, keys, strings, numbers and `true`/`false`/
  `null` in the colours of the source's highlighting, numbers as written in the file. Empty objects and arrays are
  plain `{}` and `[]`; every other object and array is a node with a triangle. Closed, a node shows
  `{ … } 3 keys` or `[ … ] 1 item` after its key. Key order and duplicate keys are kept.
- **Folding:** click a node to close or open it. **Collapse All** and **Expand All** on the left of the toolbar (while
  the preview shows) close or open every node.
- **Folds are kept:** when the file is saved or changes on disk, the preview is rendered again and
  every node that was closed stays closed (nodes are identified by their JSON Pointer, so duplicate keys fold
  together; a node that is new or moved opens). An invalid, empty or cut-off save in between does not lose the folds
  either; they come back when the text is valid again, but a node missing from a valid save is forgotten.
- **Right-click a node:** Copy JSON Path ▸ for that node ([json-yaml-paths.md](json-yaml-paths.md)); the items work while the
  preview shows the editor's current text, otherwise one disabled note says it does not.
- **Copy Formatted:** the button after the fold buttons (while the preview shows) puts the formatted text, as the view
  shows it, on the clipboard: indented with 2 spaces, comments dropped, numbers as written, a trailing newline. It is
  the text the preview shows (the saved text unless live preview is on), so other unsaved edits are not included,
  and there is no value limit. If that text is invalid or empty (no valid page was shown) nothing is copied and
  "Not copied: <reason>" (the error notice's text, or "The file is empty") shows beside the button; "Copied" and
  the message go away after 3 seconds, on the next click and when the file is rendered again.
- **Reformat in the source** (Code menu, Shortcut+Alt+L) lays out the text of the editor and keeps comments, unlike
  Copy Formatted: [json-yaml-format.md](json-yaml-format.md).
- **Scroll sync:** in Split the preview scrolls with the source like the other previews.
- **Live:** with [live preview](live-preview.md) on (the default) the preview follows the unsaved text once typing
  pauses, updated in place: folds, selection and scroll position stay. Text that does not parse keeps the last valid
  page and shows "Showing the last valid text" with the parser's message above it, until it parses again; only a file
  opened invalid shows the parser's error page. With live preview off, or for a file too large to update live, it
  updates on save.
- **JSONC:** `//` and `/* */` comments and trailing commas are accepted and left out of the formatted view (the source
  keeps them). A byte order mark is ignored.
- **Errors:** invalid JSON shows the error above what could be read before it.
- **Large files:** at most 100 000 values are shown; a note below says so. The source always shows everything.

JSON content that is not on disk (`ContentFileViewer`, e.g. a decrypted file) is shown by the same preview; its path is virtual and never read.
