# 0201. In-process symbol sources: navigation and rename for editors without a language server

- Status: accepted; amends [0146](0146-navigation.md) (Go to Definition, Find Usages, occurrences and Back/Forward
  also in editors with a symbol source; the list of places and the definition link take an editor instead of a
  binding), [0149](0149-rename-file-structure-go-to-symbol.md) (rename also in editors with a symbol source) and
  [0145](0145-code-intelligence-module.md) (a sixth kind of in-process source); see
  [0196](0196-in-process-diagnostics-sources.md), [0197](0197-key-paths-at-the-caret.md),
  [0198](0198-format-sources.md), [0084](0084-testability-logic-out-of-controls.md),
  [0054](0054-keep-source-files-small.md)
- Date: 2026-11-29

## Context
Go to Definition, Find Usages, the occurrences at the caret and Rename (ADR 0146, ADR 0149) all hang off a
`DocumentBinding`, which only editors of files a language server serves get. YAML anchors and aliases (round 5 of
the JSON/YAML tracker) are symbols too: `*base` refers to `&base`, a rename must change both, and users expect the
same keys as in a Python file. No language server runs for YAML in Thoreau; the other YAML features come from
in-process sources (diagnostics ADR 0196, key paths ADR 0197, formats ADR 0198, hover and status ADR 0145). The
seam has to know nothing about YAML: the anchor rules live in `json-yaml`, the mapping in `ide`.

## Decision
- **API** (root package of `code-intelligence`, `SymbolSource.kt`): `SourceRange(start, end)` (whole-document UTF-16
  offsets into the snapshot text), `SourceSymbol(name, nameRange, definition, usages, renamable)` (the name without a
  sigil; `definition` `null` when none is known and equal to `nameRange` on the definition itself; `usages` without the
  definition), `SourceRenameResult` (`Edits(List<OffsetEdit>)` or `Refused(message)`), and `interface SymbolSource`
  with `symbolAt(file, text, offset, cancelled)` (off the FX thread on a snapshot; a name the offset touches at its
  start or end counts, so a caret right after the name finds it), `nameError(name)` (FX thread, cheap) and
  `rename(file, text, symbol, newName)` (off the FX thread on the same snapshot). Registered with the extension
  `CodeIntelligence.addSymbolSource(appliesTo, source): AutoCloseable` (`SymbolSources.kt`, the list in
  `SymbolSources`); the first registered that applies wins, followed through renames and detached by a rename to a
  served file, like the other sources (`EditorAttachment`'s `FollowedSource`).
- **Package `sourcesymbols`** (it uses `navigation` and `rename`, which do not use it):
  - `SymbolEditor` takes each question's snapshot (file, text, version) on the FX thread, asks the source on a named
    virtual thread and brings the answer back with `Platform.runLater`; an answer for a text that changed since (an
    edit, a rename of the file), for a closed handle or after the editor closed is dropped, and the source's
    `cancelled` turns true then. A failing source answers no symbol, logged with the exception's class only (its
    message may quote the text). A jump records the caret's place and the target's in the window's history and moves
    the caret with `jumpTo` (scrolled only as needed), as `KeyPathEditor.moveTo` does.
  - `SourceNavigation`: Go to Definition jumps to `definition.start`; on the definition itself it shows the usages as
    Find Usages does; no symbol or no definition notes "No declaration found" at the name (or the word at the offset).
    Find Usages lists the usages in the target popup with the file preview (ADR 0184), sorted by place
    (`sortedUsages`); one is jumped to, none notes "No usages found". One question at a time per editor: a new one
    hides the list and drops the one on its way.
  - `SourceOccurrenceHost` plugs the source into the unchanged `OccurrenceModel`: the caret resting 0.3 s on a word
    asks; `occurrenceRanges` marks the definition as a write and the usages and the name as reads, in the same layer
    and stylesheet as a server's occurrences. While they show for the text as it is, a caret on one of the places
    counts as on the word they were asked for, so moving within a name across a non-word character (`default-env`)
    keeps them and asks nothing.
  - `SourceRename`: no symbol or `renamable = false` notes "Cannot rename this"; otherwise the rename field
    (`RenamePopupView`, ADR 0149) opens at `nameRange` with `name`, and the field's check is the source's `nameError`
    of the trimmed name (an empty name included, so the source can refuse it; the unchanged name renames nothing). It
    runs on Enter, as the field's check does for a server's rename: a refused name shows below the field, which stays.
    Enter sends `rename` with the snapshot the field opened for; a text changed while the field showed or while the
    source worked notes "The text changed. Rename again.", a `Refused` notes its message, a failure "Rename failed.",
    and `Edits` are applied with one `applyEdits` (one undo step) and the caret put where `caretAfterRename` says. A
    read-only editor notes "The file is read-only." at once, and also when the editor refuses the edits. There is no
    preview: a source renames within its file.
  - `SymbolLinks` serves the Shortcut+hover link (`DefinitionLink`): it underlines `nameRange` while the symbol under
    the mouse has a definition. As the source answers off the FX thread, the link answers from the last answer that
    covers the mouse's offset and otherwise asks (one question at a time) and shows nothing until the answer calls
    `LinkModel.refresh`. A Shortcut+click is taken where the link shows, and also on a word before the source
    answered, as for a server; it goes to the definition there.
  - `SymbolSourceFeature.attach` wires them: Shortcut+B, Alt+F7 and Shift+F6 as editor key bindings (always taken,
    as in bound editors, so the Navigate menu's accelerators never act twice); the context menu items **Go to
    Definition**, **Find Usages** and **Rename…** at the right-click's place (`AttachedSymbols.menuItems(offset)`),
    before the other sources' items, Rename disabled as "Rename… (read-only)" in a read-only editor; an edit hides the
    list; closing frees keys, stylesheets and listeners and cancels what is on its way.
- **`TargetChooser` and `DefinitionLink`** take an editor, its file, the jump and the link's enabled check instead of
  a binding; a secondary constructor keeps the binding form, so bound editors behave as before.
- **Navigate menu and Back/Forward:** `goToDefinition()`, `findUsages()`, `definitionBlocker()` and `usagesBlocker()`
  fall back to the focused editor with a symbol source (`SymbolNavigations`, one per window) when no bound editor has
  the focus; File Structure does not. `Navigation` takes the focused source editor: Back and Forward step from its
  caret, move it within its file and open other files through its host. The preview under the list reads the unsaved
  text of source editors as it does of bound ones.
- **Split:** `builtInFeatures` moved from `CodeIntelligence.kt` into `BuiltInFeatures.kt` before the additions (ADR
  0054); every public signature stayed.

Rejected:
- **A synchronous `symbolAt` on the FX thread:** a YAML index of a large file takes too long for the FX thread; the
  snapshot-and-version pattern of `FormatEditor` is already there.
- **Checking `nameError` on every keystroke:** the rename field checks on Enter for servers too; checking while typing
  would change the LSP rename field.
- **The link taking a Shortcut+click only where the underline shows:** a click before the source answered would be a
  plain click; taking it on a word too, as for a server, lets the definition note say "No declaration found" instead.
- **The click taking only words, as for a server:** the underline covers the whole name, so a click on its `-`
  (`*base-config`) or on a name of non-word characters only (`&-`) would be a plain click under a hand cursor.
- **A generic "focused extended editor" for Back:** only editors whose jumps the window records need it; key path
  jumps keep going through the host as before.

## Amendment: the YAML source (round 5, P4)
`YamlAnchorSymbols` in `ide` is the first source (registered for YAML files in `CodeIntelligenceWiring`, since ADR 0145's contributions amendment in `JsonYamlContribution`), over
json-yaml's `YamlAnchors` index. See [../features/yaml-anchors.md](../features/yaml-anchors.md).
- **Binding:** an alias binds to the nearest preceding definition in its `---` document (the index's rule, not ours).
  On an alias or an anchor, `usages` are the bound aliases and `renamable` is true; an undefined alias has no
  definition, lists the other undefined aliases of its name in the document and is not renamable.
- **Rename refusals** (re-indexed on the snapshot): an incomplete index (a syntax error: the file may have more aliases
  after it), `YamlAnchors.nameError`, a name that already is an anchor of the document, and an alias after the anchor
  that uses the new name without an anchor (renaming would bind it). Edits: one per name span of
  the anchor and its bound aliases, in text order; `&` and `*` stay.
- **Cache:** `YamlAnchorIndexCache` keeps the last (text, index) pair, compared with `==` (String checks identity
  first), thread-safe. The window-wide cache keeps one text and its index until the next question. A cancelled index is
  not kept. Shortcut+hover asks on every mouse move; the hover and the completion share the cache. Over
  `SCHEMA_TEXT_LIMIT` (5 MiB) `symbolAt` answers null and the anchor hover and completion stay out. The completion
  indexes only when the caret follows `*` and name characters.
- **Composition:** hover and completion sources are first-registered-wins per file, and YAML already had the schema's.
  `YamlHover` returns the anchor part, then the schema's part after a `---` rule; `YamlCompletionSource` answers the
  anchors when `YamlAnchors.aliasPlace` finds an alias place at the caret and otherwise gives the schema's function the
  file, text and caret read on the FX thread. The trigger characters are the schema's plus `*`. JSON keeps its sources.

## Consequences
- A source gets the keys, the context menu items and the Navigate items without its own UI; P4 of round 5 plugs the
  YAML anchors in (amended there with the YAML part).
- Names of non-word characters only (a YAML anchor `&-`) get no occurrences: they start from the word at the caret,
  as for servers. The link, Shortcut+click, Go to Definition, Find Usages and Rename ask the source there.
- Listed in [../index.md](../index.md).
