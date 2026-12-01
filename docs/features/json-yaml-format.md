# Reformat, Minify and Sort Keys in JSON and YAML editors

**Modules:** `json-yaml` (`JsonFormat`, `YamlFormat`, `SortKeys`) and `editor-intelligence` (context menu items,
Shortcut+Alt+L, the edit; [code-intelligence.md](code-intelligence.md)); `json-yaml-editor`
(`dev.sluide.editors.jsonyaml.sources.JsonYamlFormat`) maps the transforms to the seam (indent, scope, outcome),
`ide`'s `CodeMenu.kt` is the Code menu and `JsonYamlContribution` registers the two sources; decision in
[ADR 0198](../adr/0198-format-sources.md)

Config files are written by hand and by tools, and their layout drifts. Reformat lays a file out the same way every
time, Minify squeezes JSON, Sort Keys puts mappings in order, each as one undoable edit and with the comments kept.

## Where it applies
The same editors as the [live checks](json-yaml-checks.md) and [key paths](json-yaml-paths.md): the source of the JSON
and YAML previews, the Compose and workflow views' source, the HTTP client's environment files.
- **JSON:** `.json`, `.jsonc`, `.geojson`, `.tfstate` and the other JSON files the viewers open, and JSON Lines
  (`.jsonl`, `.ndjson`). The dialect is taken from the file's name at each run.
- **YAML:** `.yml` and `.yaml`. YAML has no Minify.

## Entry points
- **The editor's context menu:** **Reformat File**, **Minify File** (JSON only), **Sort Keys**. With a selection they
  read **Reformat Selection**, **Minify Selection**, **Sort Keys in Selection**. In a read-only editor they are
  disabled and show " (read-only)" after the label.
- **Shortcut+Alt+L** (Cmd+Option+L on macOS) runs Reformat in the focused editor.
- **Code menu**, after Navigate: Reformat File (Shortcut+Alt+L), Minify File, Sort Keys. The labels follow the focused
  editor ("Reformat Selection" with a selection) and an item is disabled while the menu shows when no focused editor
  offers it or the file is read-only. When the menu hides the items are enabled again, so the accelerator runs where no
  editor took the key (it then does nothing); in an editor the editor's own binding takes the key, so a press acts once.

## Scope
- **No selection:** the whole file. **A selection:** the smallest value (JSON) or node (YAML) that covers it, so a
  selection inside a string or a number formats the member around it. In JSON Lines: the lines the selection touches.
- The whole text must parse even for a selection; otherwise the action says "Line N has a syntax error.".
- Strings, numbers, literals, YAML scalars, tags and anchors stay exactly as written. The final newline stays as the
  file had it.

## Indentation
From the editor's indent style, the one Tab uses (`.editorconfig`, else detected from the file, else the language's
default; [ADR 0023](../adr/0023-indentation-from-editorconfig.md)). JSON may indent with tabs. YAML always indents with
spaces: a tab style gets as many spaces as a tab is wide.

## What each action does
- **Reformat JSON:** one member or element per line, `"key": value`, one indent unit per level; `{}` and `[]` stay; a
  trailing comma in JSONC stays. A same-line comment stays at the end of its line, an inline block comment inline, an
  own-line comment on its own line; a container that holds only comments expands. One blank line stays where the
  source had any, none at the start of a container or the file. JSON Lines: each line as `{"a": 1, "b": [1, 2]}`, blank
  lines kept.
- **Minify (JSON):** no whitespace, no comments, no trailing commas; JSON Lines per line.
- **Reformat YAML:** layout only; it edits gaps and indentation and never writes the document again. Children sit one
  unit deeper than their parent, `key: value` and `- item` with one space. Sequence dashes are indented or compact as
  the file's majority has them (indented on a tie). Comments take the next content line's indentation. One-line flow
  collections get normalized spacing; multi-line scalars and flow collections shift as written. `? ` keys, `---`, `...`
  and directives stay. Trailing whitespace goes and a run of blank lines becomes one.
- **Sort Keys:** every object or mapping in scope in natural, case-insensitive order with ties by code point (stable;
  duplicates keep their order). Arrays and sequences keep their order. A member moves with the own-line comments
  directly above it, its trailing comment and its inner layout. Separators, commas and blank lines stay by position.
  YAML `<<` stays first, mappings with non-scalar keys keep their order, flow mappings and every document are sorted.

## Notes
At the caret, one of: "Already formatted", "Already minified", "Keys already sorted", the transform's refusal
("Line 3 has a syntax error."), "The text changed. Try again." (an edit while it worked), "The file is read-only.",
"Reformat failed." (or "Minify failed.", "Sort Keys failed.").

## Safety
- **Re-check:** each transform checks its own output before answering. Reformat and Minify keep the significant JSON
  token sequence (Minify ignores comments and trailing commas), or the YAML event stream plus each comment's text; Sort
  Keys' output must parse and have the input's fingerprint (mappings as multisets, aliases as the nodes they resolve
  to). A failed check says "<Action> would change the data; nothing was changed." and changes nothing.
- **64 MiB guard:** a result over 64 MiB is refused ("The result would be larger than 64 MiB."), checked while it is
  built, as indenting a deep minified file grows quadratically. YAML deeper than 200 levels is refused.

## Caret and undo
The edit replaces only the part of the text that differs, as one undo step (Shortcut+Z) that marks the file dirty;
change markers stay, and the view scrolls only as far as needed to show the caret. Reformat and Minify keep the caret
on the same character, counted by the non-whitespace characters before it; Sort Keys moves it with its member. The
work runs in the background on a snapshot; a text that changed meanwhile drops the result with a note.

## Known limits
- Reformat keeps the trailing blank lines after a `|` block scalar and the trailing spaces on the lines of multi-line
  plain and quoted scalars.
- Block scalars shift by their collection's column change.
- Sort Keys refuses a `|` block scalar that would move to the end of a file without a final newline.
- Sort Keys refuses aliases to self-referencing anchors, and an alias that would come before its anchor.
- An own-line comment moves with the key below it only at that key's column; one deeper trails the member above, any
  other stays where it is.
- On GNOME, Ctrl+Alt+L locks the screen by default; use the Code menu or the context menu there.

## Not included
Reformat on save, language-server formatting behind Reformat File, Minify for YAML, JSON5.
