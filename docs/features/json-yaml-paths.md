# Key paths in JSON and YAML editors

**Modules:** `json-yaml` (`KeyPaths`, `KeyPathIndex`, `KeyPathNotation`) and `editor-intelligence` (status crumbs, menus,
Go to field; [code-intelligence.md](code-intelligence.md)); `json-yaml-editor`
(`dev.sluide.editors.jsonyaml.sources.JsonYamlKeyPaths`) maps the index to the seam (labels, prefixes, copies) and
its `JsonYamlContribution` registers the two sources; decision in
[ADR 0197](../adr/0197-key-paths-at-the-caret.md)

People need the path of a value all the time (jq, yq, kubectl, Helm, Spring). The editor shows the path of the value at
the caret in the status line, copies it in four notations and jumps to a typed path.

## Where it applies
The same editors as the [live checks](json-yaml-checks.md): the source of the JSON and YAML previews, the Compose and
workflow views' source, the HTTP client's environment files.
- **JSON:** `.json`, `.jsonc`, `.geojson`, `.tfstate` and the other JSON files the viewers open, and JSON Lines
  (`.jsonl`, `.ndjson`, where each line is a document of its own).
- **YAML:** `.yml` and `.yaml`.
A rename within the editor (say `a.json` to `a.jsonl`) indexes again with the new name.

## The status line
The path of the value at the caret, as crumbs in the status line below the text, on the left right after the caret
position (the place zone, ADR 0213), e.g.
`spec › containers › [1] › image`.
- A key shows as its name; control characters are escaped (`\n`, `\t`, `\u0001`) and a label longer than 40
  characters is cut to 40 followed by `…` (a cut never splits a character or an escape). An array item is `[1]`. A YAML
  key that is a collection shows as `?`, an alias key as `*name`.
- With several YAML documents (`---`) the path starts with `doc 2 ›`; in JSON Lines with `line 3 ›` (the line of the
  file, blank lines counted). A single YAML document, or plain JSON, has no prefix; JSON Lines always shows `line N`.
- The root value, with no segments, shows `root`. A caret on no value (blank text, after the first syntax error)
  shows nothing; the bar keeps its height.
- More than 8 crumbs show the first one, `…` and the last 6. The `…` and the whole item have a tooltip with the full
  jq path (none for the root or a path that has no jq form).
- **Left-click** on a crumb moves the caret to that ancestor: its key for a member, the `-` of an item in a YAML block sequence, else the start of its value. The
  editor keeps the focus, and Back returns.
- **Right-click** on the item opens the copy menu (below).
- **In the preview:** right-clicking a node of the JSON or YAML preview offers Copy JSON/YAML Path for it. With live
  preview on, the items work on an edited file as soon as the page has caught up with the text; until then one
  disabled note says the page is not current.
- The index is built in the background: at once, then `max(300 ms, 200 ms per MiB)` after the last change. While a
  newer text waits for its index the last path stays, dimmed, and its crumbs are not clickable.

## Which node is at the caret
The innermost node whose range contains the caret, ends included. A member's range runs from its key to the end of its
value. A caret between members (whitespace, a comma) belongs to the enclosing container.

## Copy JSON Path / Copy YAML Path
A submenu of the editor's context menu, named after the format, and the same items on a right-click on the status
item. Each item shows its text, e.g. `jq / yq   .spec.containers[1].image`; a click puts the text on the clipboard and
shows "Copied <text>" at the caret.
- While the index is not current the menu shows "(checking…)" instead of the items; where the caret is on no value it
  shows "(no value at the caret)".
- **jq / yq:** `.name` for a key matching `[A-Za-z_][A-Za-z0-9_]*`, else `."key"` as a JSON string; an index is
  `[1]`; a path that starts with an index is `.[0]`.
- **JSONPath** (RFC 9535): `$.name` for the same names, else `$['a.b']` with `\'` and `\\` escaped; `[1]`.
- **JSON Pointer** (RFC 6901): `/` and the key with `~` as `~0` and `/` as `~1`; an index is its number.
- **Dotted** (Spring, Helm): keys joined by `.`; a key with `.`, `[` or `]`, an empty key, or one with whitespace at
  either end, or a first key starting with `/` or `$`, is written `[key]`, as Spring writes map keys; `[1]` for an
  index. A key with `]` right before `.` or `[`
  (`x][y`) cannot be read back, so it has no dotted form.
- **Disabled items** say why: "(at the root)"; "(a key that is not a string)" for a path through a YAML collection or
  alias key; "(not expressible in this notation)" for the Dotted item of a key like `x][y`.
- Copies never include the document or line number: tools address those separately.
- **Shortcut+Alt+Shift+C** (Cmd+Option+Shift+C) copies the jq / yq path with the same note. It acts only in JSON and
  YAML editors. Where it cannot copy it says why at the caret: "No value at the caret", "At the root", "A key that is
  not a string".
- **Stale text:** when the text changed since the last index, the copy key, the status item's menu and Go to start a
  run at once and act when it arrives. If the text changed again in between, they note "The text changed. Try again."

## Go to JSON Path… / Go to YAML Path…
**Shortcut+Alt+Shift+G** (Cmd+Option+Shift+G), the context menu, and **Navigate → Go to JSON/YAML Path…** (disabled
while no focused editor has key paths) open a field at the top centre of the editor. Enter jumps and closes it, Escape
closes it and gives the focus back; so do a click outside, the field losing the focus and the window moving. Enter on
an empty field does nothing.
- The notation is told by the first character: `/` is a JSON Pointer, `$` JSONPath, `.` jq, anything else dotted.
  `.` and `$` alone go to the root value of the document (`/` alone is the key `""`).
- Only names and indexes are supported: wildcards and filters answer "Only names and indexes are supported."; a
  malformed path says "Not a path: ...".
- A path that leads nowhere keeps the field open with "Not found: <the first segment without a match>".
- The search runs in the document (YAML) or line (JSON Lines) that holds the caret. An empty document says "Not
  found: the document at the caret has no value".
- Enter moves the caret to the key of a member, the `-` of an item in a YAML block sequence, else the start of the value, reveals it and records a Back entry.

## The preview
Right-clicking a node in the formatted JSON or YAML preview opens the same Copy ... Path items for that node (no menu
where there is no node). The items work while the preview shows the editor's current text (ADR 0209); otherwise
there is one disabled note "(the preview does not show the current text)". In a YAML row like `- name: app` a
right-click on `name` copies the path of that member, one on the `-` or the blank part of the row the path of the
item. Copying there puts the text on the clipboard without a note. See
[json-preview.md](json-preview.md) and [yaml-preview.md](yaml-preview.md).

## Invalid text
The index covers the text before the first syntax error; containers still open there end at the error.

## What is not there
No wildcards or filters in Go to, no copy of the value itself, no document or line in copies, and no paths for other
languages. Ideas left for later: [json-yaml-editing.md](../ideas/json-yaml-editing.md). No settings, no network.
