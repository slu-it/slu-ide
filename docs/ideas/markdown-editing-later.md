# Markdown editing: ideas left for later

[ADR 0206](../adr/0206-markdown-editing-helpers.md) added the editing helpers of the Markdown source
([markdown-editing.md](../features/markdown-editing.md)). Left out when the round was planned:
- **Floating selection toolbar:** a small popup with the formatting buttons above a selection.
- **Table grid dialog:** edit a table in a spreadsheet-like grid and write it back.
- **Live table alignment:** re-pad the columns while typing (today on Tab, Enter, the Table actions and Reformat).
- **Drops from the operating system:** files dragged from Finder or a file manager (today only Thoreau's explorer).
- **Links follow renames:** rewrite relative links and images when a file is renamed or moved.
- **Decrypted Markdown and TODO cards:** the helpers in confidential (decrypted) Markdown and in the TODO panel's cards.
- **Footnotes and emoji shortcodes:** inserting them (the preview renders neither today).
- **Auto-pairing:** typing `*`, `` ` `` or `[` inserts the closing marker.
- **Remote links:** checking `https` links (would need a network request, `docs/safety.md`).

Found while building it:
- **Grapheme clusters in table widths:** an emoji ZWJ sequence counts as the sum of its parts, so its column is padded
  too wide.
- **Escaped pipes in table cells:** commonmark 0.30 places inline spans one character early after each `\|`, so a link
  behind it is not checked and its words not counted; fixed only by a newer commonmark or a span correction.
- **Completion in more places:** link reference definitions (`[x]: path`) and destinations that span lines.
- **Re-check on changes elsewhere:** `other.md#anchor` is checked against the saved file only when this file changes.
- **`name` anchors:** they count for the check (as on GitHub), but the preview's sanitiser drops `name`, so the preview
  cannot jump there.
- **Other applications' windows:** a window of another application over the editor does not stop an explorer drop
  (JavaFX cannot see it).
- **Keys on Windows:** alternatives for the Shortcut+Alt actions (headings, link, task), which are not bound there
  because AltGr reaches JavaFX as Ctrl+Alt.
- **The `/` root:** a destination starting with `/` is the project root for the check and the completion, but the
  preview opens it from the file system root; one rule for all three.
