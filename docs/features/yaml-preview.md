# YAML preview

**Module:** `json-yaml-editor` (`dev.sluide.editors.jsonyaml.yaml`) — `YamlFileViewer` and `YamlPreview` /
`YamlRenderer` in the shared `PreviewFileView` of `editor-preview` ([previews.md](previews.md)); decision in
[ADR 0079](../adr/0079-yaml-preview.md)

YAML files show their highlighted source with a formatted, foldable view beside it, like [JSON](json-preview.md) and
[XML](xml-preview.md).

- **Files:** `.yml` and `.yaml`. GitHub Actions workflows (directly in `.github/workflows`) keep their
  [graph view](github-actions-graph.md); compose files (`compose.yaml`, `docker-compose.yml`, `compose.<part>.yaml`, …)
  open in the [Compose view](docker-compose.md) instead ([ADR 0119](../adr/0119-compose-files.md)).
- **Live checks:** the source shows errors and warnings as you type ([json-yaml-checks.md](json-yaml-checks.md));
  an invalid save while a valid page shows keeps that page with a notice; only a file opened invalid shows the
  preview's own error.
- **Modes:** the toolbar's **Source**, **Split** and **Preview**. A file opens in **Split**, the focus in the source
  so it can be edited at once ([ADR 0050](../adr/0050-focus-when-a-file-tab-is-shown.md)).
- **Zoom:** the formatted view zooms as a document: [previews.md](previews.md#zooming-documents).
- **What it shows:** one entry or item per line in block style, indented by 2, in the colours of the source's
  highlighting: keys, quoted and block scalars, booleans and null, numbers, anchors, aliases, tags and directives.
  Flow collections (`{a: 1}`, `[x, y]`) are shown expanded; empty ones stay `{}` and `[]`. Scalars show as written
  (quotes, escapes, `0x1F`); multi-line scalars and block scalars (`|`, `>`) are indented under their key. Anchors and
  aliases show as written and the written view never expands them (`<<: *base`; **Resolved** below does); in the
  editor they are symbols ([yaml-anchors.md](yaml-anchors.md)). Duplicate keys are kept. Comments are left out.
- **Collections:** a non-empty mapping or sequence is a node with a triangle; closed, it shows `… 3 keys` (`1 key`) or
  `… 2 items` (`1 item`). A list item that is a mapping starting with a plain entry shows compactly
  (`- name: web … 3 keys`). Keys that span lines or are collections show as `? key` / `: value`.
- **Several documents** in one file are separated by `---` lines; directives (`%YAML`, `%TAG`) are shown. Documents do
  not fold themselves, only their contents.
- **Folding:** click a node to close or open it. **Collapse All** and **Expand All** on the left of the toolbar (while
  the preview shows) close or open every node.
- **Folds are kept** when the file is saved or changes on disk, by the node's path (`/0/spec/containers/1`: the
  document's index, then keys and item indices); a new or moved node opens. An invalid, empty or cut-off save in
  between does not lose the folds; a node missing from a valid save is forgotten.
- **Right-click a node:** Copy YAML Path ▸ for that node (on a row like `- name: app`: for the key on `name`, for the
  item elsewhere on the row) ([json-yaml-paths.md](json-yaml-paths.md)); the items work while the preview shows the
  editor's current text, otherwise one disabled note says it does not.
- **Copy Formatted:** the button after the fold buttons (while the preview shows) puts the formatted text, as the view
  shows it, on the clipboard: block style, indented with 2 spaces, flow collections expanded, scalars as written,
  comments dropped, `---` between documents, a trailing newline (a block scalar that ended the file without one gets
  `-` chomping, `|-`, so its value stays the same). It reads back as the same YAML. It is the text the
  preview shows (the saved text unless live preview is on), so other unsaved edits are not included, and there is no
  node limit. If that text is invalid or empty (or holds only comments; no valid page was shown) nothing is copied and
  "Not copied: <reason>" (the error notice's text, or "The file is empty") shows beside the button; "Copied" and
  the message go away after 3 seconds, on the next click and when the file is rendered again.
- **Reformat in the source** (Code menu, Shortcut+Alt+L) lays out the text of the editor and keeps comments, unlike
  Copy Formatted: [json-yaml-format.md](json-yaml-format.md).
- **Scroll sync:** in Split the preview scrolls with the source like the other previews (an entry is placed at its
  key's line).
- **Live:** with [live preview](live-preview.md) on (the default) the preview follows the unsaved text once typing
  pauses, updated in place: folds, selection and scroll position stay. Text that does not parse keeps the last valid
  page and shows "Showing the last valid text" with the parser's message above it, until it parses again; only a file
  opened invalid shows the parser's error page. With live preview off, or for a file too large to update live, it
  updates on save. Folds are kept apart for the written and the resolved page; toggling Resolved loads the other page
  whole. A byte order mark is ignored.
- **Errors:** invalid YAML shows `Line N, column M: …` (with the line the unclosed or misindented part started on)
  above what could be read before it. Tabs used for indentation are errors, as in YAML.
- **Resolved:** the **Resolved** toggle (tooltip "Show aliases and << merges expanded", after Copy Formatted, while the
  preview shows; it does not take the focus) shows the text with aliases and merges expanded. It belongs to the
  tab, is off when the tab opens and is not remembered; toggling renders the text again in the other mode.
  - An alias is replaced by a copy of its anchored node; it binds to the nearest definition of its name before it in
    the same document (anchors never cross `---`); one without a definition stays `*name`.
  - A `<<` key (plain, untagged) with an alias of a mapping, or a sequence of such aliases, is replaced by those
    mappings' entries, at its place: local keys win, in a sequence earlier mappings win over later ones, overridden
    keys are left out, and merges inside a merged mapping apply too. Any other `<<` entry stays as written, its
    value too (aliases in it are not replaced). Keys are the same by tag and text: a quoted
    `"x"` and a plain `x` are one key, `"on"` and `on` are not (a plain `on` is a boolean). Unlike in SnakeYAML, whose
    composer compares constructed values, `0x1F` and `31`, `yes` and `true`, and equal collection keys count as
    different keys.
  - An alias inside the node it refers to, directly or through other aliases, stays `*name` and shows "(recursive)".
  - Alias keys (`*a : v`) stay as written. Anchors stay where they are defined; copies do not repeat them (tags stay).
  - Copied content is dimmer and the first line of each copied entry or item (or of a key whose value is an alias)
    has a small `from *base` note. Copies sit at the line of their alias for scroll sync, and have no Copy YAML Path
    menu (a written entry under a merged first entry of a list item keeps it). The folds of the written and the
    resolved view are kept apart (the segments of copied nodes start with `~2`, `/0/server/~2ports`, which no written
    path does), so toggling back finds each as it was.
  - The caps below count the expansion, so a YAML bomb ends before it exists (a billion-laughs file in milliseconds).
    Every copied node counts towards the 100 000 nodes, and so does every alias of a merge and every entry a merge
    leaves out. Merging counts as nesting: a chain of merges deeper than 200 is an error.
  - The page cap below holds for the expansion too, so copies of a long scalar or key end at it. The node cap ends the
    page at the note "Showing the first 100 000 nodes."
  - **Copy Formatted always copies the file as written**, never the resolved form.
- **Safe by design:** tags never create objects, and aliases are only expanded in the Resolved view, within the node
  cap, so YAML bombs and type gadgets do nothing.
- **Large files:** at most 100 000 nodes are shown (in the Resolved view the expanded ones too), and nesting deeper
  than 200 levels is an error; a note or notice says so. A page, written or resolved, also holds at most 20 000 000
  characters of tree (rows, attributes and fold paths, which repeat the keys above them): the row that would pass
  that is left out with all after it, and the note "Showing the first part of the page: its size limit was reached."
  shows. The source always shows everything.

YAML content that is not on disk (`ContentFileViewer`, e.g. a decrypted file) is shown by the same preview; its path is virtual and never read.
