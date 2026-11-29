# 0198. Format sources: Reformat, Minify and Sort Keys in the source

- Status: accepted; amends [0145](0145-code-intelligence-module.md) (a fourth kind of in-process source),
  [0141](0141-editor-api-for-language-features.md) (the editor API `indentStyle`) and
  [0196](0196-in-process-diagnostics-sources.md)/[0197](0197-key-paths-at-the-caret.md) (a detached source gives the
  menu no items); see [0023](0023-indentation-from-editorconfig.md), [0084](0084-testability-logic-out-of-controls.md)
- Date: 2026-11-28

## Context
Thoreau has no Reformat for any language; the only formatting is Copy Formatted in the JSON and YAML previews, which
drops comments and goes to the clipboard. Round 3 of the JSON/YAML editing work reformats, minifies and sorts keys in
the editor itself, keeping comments and everything written. As with the checks and the key paths
([ADR 0196](0196-in-process-diagnostics-sources.md), [ADR 0197](0197-key-paths-at-the-caret.md)), the formats stay
out of `code-intelligence`: it needs a seam for "a new version of this text or of a part of it" from a module that knows
the format, computed in the background, applied as a user edit.

## Decision
- **Generic seam** (root package, `FormatSource.kt`): `enum FormatAction(verb, unchanged)` with `REFORMAT`, `MINIFY`
  and `SORT_KEYS`; `FormatRequest(text, selection, caret, indent)` (`selection` `null` when empty, `indent` the
  editor's `IndentStyle`); `sealed FormatResult`: `Changed(start, end, text, caret)` (replace `[start, end)` of the
  request's text; `caret` an offset in the text after the replacement), `Unchanged`, `Refused(message)`; and
  `interface FormatSource { actions; format(file, action, request, cancelled): FormatResult? }`, called off the FX
  thread on the snapshot, returning `null` once `cancelled()` is true. Every offset is a whole-document UTF-16 offset.
  Nothing in it is JSON's: a language server's `textDocument/formatting` can serve `REFORMAT` later through the same
  seam (ideas page).
- **Registration:** `CodeIntelligence.addFormatSource(appliesTo, source): AutoCloseable` (FX thread), the list in
  `FormatSources`; like the other in-process sources the first registered that applies is attached to an editor no
  language server serves, live on add and close, detached by a rename to a served file or one no source applies to,
  and told of a rename it stays for. `EditorAttachment` follows it with its `FollowedSource`; the editor's one context
  menu provider shows its items after the key path items. A `FollowedSource` closed with its editor (or window) now
  forgets its handle, so the provider, still asked by a disposed editor's menu, gives no items of any source.
- **Per editor** (`format/FormatEditor`, FX-free; `format/FormatFeature` attaches it with a `CaretNote`, the key binding
  and the window's registry):
  - Context menu: one item per action the source offers, in the enum's order, labelled by `formatLabel(action,
    hasSelection)`: Reformat File / Reformat Selection, Minify File / Minify Selection, Sort Keys / Sort Keys in
    Selection, asked each time the menu shows. In an editor that cannot apply edits (read-only, locked) the items are
    disabled with " (read-only)" appended. The Reformat item shows the key, which the binding takes.
  - `REFORMAT_KEYS` (Shortcut+Alt+L, beside the other key constants) is an editor key binding, consumed only when the
    source offers Reformat.
  - **Threading:** a run captures text, selection, caret, `indentStyle` and the file on the FX thread, calls the source
    on the injected executor (a `NamedThreads` virtual thread, `format-source`), and comes back through the injected
    `dispatch` (`Platform::runLater`). One run at a time per editor: a request while one is out is taken (the key is
    consumed) and ignored. A change of the text, a rename and the detach set the run's `cancelled()`.
  - **Back on the FX thread, in order:** a detached editor drops the result; a text version that changed since the
    snapshot (a counter raised on every `onTextChange` and on a rename the source stays for, since a source may read the
    name) applies nothing and notes "The text changed. Try again."; a source that threw is logged with the action and
    the exception's class only (its message may quote the text) and notes "<verb> failed."; `Changed` is applied;
    `Unchanged` notes the action's `unchanged` ("Already formatted", "Already minified", "Keys already sorted");
    `Refused` notes its message; `null` (cancelled) does nothing.
  - **Shrink, edit, caret, undo:** off the FX thread the `Changed` is shrunk with `TextReplacement.between` over the
    replaced range to the part that differs, one `OffsetEdit` at absolute offsets (an empty one counts as `Unchanged`;
    a range outside the snapshot fails like a throwing source). It is applied with `applyEdits` (one undo step, a user
    edit: the file turns dirty, the checks and key paths rerun through their listeners, no navigation history), then
    `moveCaret(caret)`, which scrolls only as far as needed to show the caret (RichTextFX's `requestFollowCaret`, unlike
    `jumpTo`); the focus stays in the editor. A request in an editor that cannot apply edits notes "The file is
    read-only." at once, without a snapshot or a run; `applyEdits` refusing (the editor turned read-only meanwhile)
    notes the same.
  - **Notes** are a `CaretNote` at the caret, so they are caret overlays (ADR 0196) and replace a hover or a list. A long note wraps (ADR 0145).
  - **Detach** (rename away, close, window close) cancels the run out and drops its result, removes the key binding,
    leaves the menu provider without items and hides the note.
- **Window** (`format/FormatNavigations`, one per window like `KeyPathNavigations`): `format(action)` runs on the
  focused editor whose source offers the action (`false` without one), `formatBlocker(action)` is `null` when that
  editor can apply edits, else "No editor that can <verb lowercased> has the focus" or "The file is read-only", and
  `formatLabel(action)` the label for that editor's selection, else the "File" form. The Code menu in `ide` uses them
  as `NavigateMenu` uses Go to Path: its accelerator is the binding's, items disabled while the menu shows, enabled on
  hide.
- **Editor API** (file-viewers, amends ADR 0141): `ExtensibleCodeEditor.indentStyle` (default `IndentStyle.DEFAULT`),
  the code view's live `CodeView.indentStyle` that Tab uses (`.editorconfig`, else detected, else the language's
  default; taken again on a move, ADR 0023). `code-intelligence` declares `api(text-editing)` for `IndentStyle` and
  `TextReplacement`.
- **What sources promise** (the JSON and YAML transforms in `json-yaml`, mapped in `ide`):
  - Safety re-check: each transform checks its own output before answering, and answers `Refused("<Action> would change
    the data; nothing was changed.")` with a log line without content when it fails. Reformat and Minify keep the
    significant JSON token sequence (Minify also ignores comments and trailing commas), or the YAML event stream without
    marks plus each comment's text and the number of nodes before it; Sort Keys' output parses and has the input's
    canonical fingerprint: a streaming 64-bit hash in which each mapping is a multiset of entries with duplicate keys
    numbered by occurrence, YAML aliases count as the node they resolve to, and comments and layout are left out. It is
    linear and iterative (100 000-deep JSON) rather than an exact comparison of sorted trees, which suffices to catch
    the transform's own bugs.
  - Size guard: a result over 64 MiB is refused ("The result would be larger than 64 MiB."), checked while it is built,
    as indenting a deep minified file grows quadratically. Invalid text is refused with "Line N has a syntax error."
    (also for a selection: the whole text must parse); YAML deeper than 200 levels is refused.
  - Scope: the whole file, or with a selection the smallest value or node covering it (JSON Lines: the lines it
    touches). Strings, numbers, literals, YAML scalars, tags and anchors are kept exactly as written. The final newline
    stays as the file had it. Caret: Reformat and Minify keep it on the same character by counting non-whitespace
    characters before it (Minify skips dropped comments; in whitespace it goes to the next token); Sort Keys moves it
    with its member.
- **Layout rules** (condensed; details in the JSON/YAML feature page):
  - JSON Reformat: one member or element per line, `"key": value`, one indent unit (tabs allowed) per level, `{}` and
    `[]` kept, a JSONC trailing comma kept; a same-line comment stays at the line's end after the comma, an inline block
    comment inline, an own-line comment on its own line; a container holding only comments expands; one blank line
    where the source had any, none at a container's or the file's start. JSON Lines: each line as
    `{"a": 1, "b": [1, 2]}`, blank lines kept.
  - Minify (JSON only): no whitespace, comments and trailing commas dropped, JSON Lines per line.
  - YAML Reformat (layout only, edits gaps and indentation, never re-emits): children at parent plus one unit, `key:
    value` with one space; sequence dashes indented or compact by the file's majority (indented on a tie); comments take
    the next content line's indentation; block scalar content shifts with its owner; multi-line scalars and multi-line
    flow collections shift as written, one-line flow collections get normalized spacing; `? ` keys, `---`, `...` and
    directives kept; trailing whitespace removed, blank runs collapsed to one; spaces only (`tabWidth` spaces for a tab
    style).
  - Sort Keys: natural, case-insensitive order with code point ties (stable, duplicates keep their order), recursive in
    scope, arrays and sequences unchanged; a member moves with its directly attached own-line comments, its trailing
    comment and its inner layout. An own-line comment is attached to the key below it only when it starts at that key's
    column (counted in characters, a tab is one); one deeper, right below a member, trails that member, and any other
    stays where it is, because the indentation before a moved comment stays in its slot and would land on another key;
    separators, commas and blank lines stay by position; YAML `<<` stays first, mappings with non-scalar keys keep their
    order, flow mappings and every document are sorted, and an `*alias` that would come before its `&anchor` refuses the
    action ("Sorting would put *name before &name."), as does an alias that reads a collection holding an alias to one
    of its own open ancestors ("Sort Keys can't check aliases to self-referencing anchors; nothing was changed."), whose
    fingerprint says only relatively where it points.

Rejected:
- **Copy Formatted's or the converters' writers:** they parse into Jackson trees and lose comments, flow style and
  spelling.
- **Replacing the whole text with the result:** the caret, scroll position and the change markers would jump, and the
  undo step would hold the whole file; shrinking keeps the edit as small as the change.
- **Running the source on the FX thread:** a large file would freeze the window; the version check makes the background
  safe.
- **A second run beside one out:** like the checks, a source that ignores `cancelled()` would pile up threads.

## Consequences
- A module can offer Reformat, Minify and Sort Keys for its formats without knowing editors, and a language server's
  formatting can join behind Reformat File.
- An edit while a large file formats drops the result with a note; the user runs it again.
- Shortcut+Alt+L is GNOME's default screen lock, so there the menus serve.
- The format items come after the other source items without a separator of their own (the editor's one separator
  precedes all extension items).
- Listed in [../index.md](../index.md).
