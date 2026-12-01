# YAML anchors

In YAML editors an alias `*name` and its anchor `&name` are symbols: Go to Definition, Find Usages, occurrences and
Rename work on them with the keys of the language-server editors, a hover on an alias shows its value, and `*` completes
the anchors in reach. Decisions: [ADR 0201](../adr/0201-in-process-symbol-sources.md).

## Where it applies
- Every YAML editor (`.yml`, `.yaml`): files in tabs, the source of the YAML preview, of the Compose and the workflow
  views. JSON editors have no anchors and are not touched.
- The editor must be writable for Rename; the others work in a read-only one too.
- Over 5 MiB of text (the schema's limit, `SCHEMA_TEXT_LIMIT`) there is no navigation, rename, anchor hover or `*`
  completion; the schema's part stays as it is. The two anchor warnings still apply above it.

## The binding rule
- An alias binds to the nearest **preceding** definition of its name in the same `---` document. A redefined anchor
  (`&x` twice) starts a new group: the aliases below the second definition belong to it.
- Anchors never cross documents: an alias in the next document does not see an anchor above `---`.
- An alias with no definition before it is undefined (also when the name is defined further down); round 1's check
  `undefined-alias` reports it.
- The index covers the text up to the first syntax error. Places after it find nothing, and Rename refuses.

## Go to Definition
- **Shortcut+B**, the Navigate menu and the context menu on an alias (also `<<: *base` and alias keys) jump to the name
  of its anchor and are recorded in Back and Forward.
- **Shortcut+hover** over an alias underlines it as a link once the answer is in; **Shortcut+click** jumps. An
  undefined alias shows no link; the jump says "No declaration found".
- On an anchor the same action lists its usages, as Find Usages does.

## Find Usages and occurrences
- **Alt+F7** on an anchor or alias lists the aliases bound to that anchor with the file preview; one usage jumps
  directly; none says "No usages found". On an undefined alias it lists the other undefined aliases of its name in the
  document.
- The caret resting on an anchor or alias name highlights the anchor and all its aliases.

## Rename
- **Shift+F6** or "Rename…" on an anchor or alias opens the inline field at the name. Enter renames the anchor and all
  aliases of its binding group in one undo step, with no preview. Only the names change; `&` and `*` stay.
- Refused when Enter is pressed (the field stays open, the message shows below it): an empty name, white space,
  `[ ] { } ,`, `/ . * &` and `:`, control characters.
- Refused after Enter, as a note at the name (nothing changes): a name that is already an anchor in that document
  ("&x already exists in this document."), an alias after the anchor that uses the new name without an anchor
  ("*x is used in this document without an anchor; renaming to x would bind it."), and any rename while the text has
  a syntax error ("Fix the syntax error first; the file may have more aliases after it.").
- An undefined alias cannot be renamed ("Cannot rename this").
- A read-only editor notes "The file is read-only."; text that changed meanwhile notes "The text changed. Rename
  again.".

## Hover
F1 or the mouse on an alias with a bound anchor shows
- the anchored node's source text as written in a `yaml` block: from after `&name` to the node's end, continuation
  lines dedented by their common indent, at most 20 lines, then `… N more lines` outside the block. Each line is cut
  at 200 characters with `…`, and the block at 4,000 characters, then `… more`;
- ``Anchor `&base`, line 3``, the line of the anchor.

A value that contains a backtick fence is shown in a longer fence. With a schema hover at the same place the anchor part
comes first, a rule `---` and the schema's documentation below. An undefined alias or an anchor itself has no anchor
part.

## Completion
After `*` (typing it triggers the popup; Ctrl+Space in a started alias name does too) the popup offers the anchors
defined above the caret in the same document, the nearest definition per name: label the name, detail the first
non-empty line of the value (60 characters, then `…`). Taking one replaces the name part only. The text is not indexed
unless the caret follows `*`. Elsewhere the schema's completion answers as before.

## Warnings
`unused-anchor` and `redefined-anchor` are live checks; see [json-yaml-checks.md](json-yaml-checks.md).

## Preview
The YAML preview's **Resolved** mode expands aliases and `<<` merges; see [yaml-preview.md](yaml-preview.md).

## Known limits
- Names made of characters that are no word characters only (`&-`) get no occurrences (they start from the word at the
  caret); the link, Go to Definition, Find Usages and Rename work on them.
- The completion and the hover build the full index on a cache miss, without cancellation, for a text up to 5 MiB;
  the `*` completion also rescans the text before the caret.
- After a syntax error nothing below it is found; rename waits until it is fixed.

## Not included
- Anchors in File Structure, a "Remove anchor" quick fix, a hover with the resolved value (merges applied), anchors
  across documents (YAML forbids them), Rename across files (anchors are file-local), schema checks with merges
  expanded.

## Implementation
`json-yaml-editor`, package `dev.sluide.editors.jsonyaml.sources`: `YamlAnchorSymbols` (the symbol source over
`YamlAnchors` of json-yaml, with `YamlAnchorIndexCache`, one entry, shared with the hover and the completion),
`YamlHover` (`anchorHover` composed with the schema hover), `YamlCompletionSource`; registered in
`JsonYamlContribution`.
