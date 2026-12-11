# 0213. Status line of text editors

- Status: accepted; amends [0020](0020-editing-and-saving-files.md), [0098](0098-windows-1252-fallback.md), [0108](0108-code-editor-extensions-and-context-menu.md), [0145](0145-code-intelligence-module.md), [0151](0151-workspace-folders-per-project.md), [0206](0206-markdown-editing-helpers.md), [0211](0211-shared-markup-editing-library.md), [0212](0212-asciidoc-editing-helpers.md)
- Date: 2026-12-10

## Context
The code views had a status bar below the text that was only a hook: each code editor extension appended a node
(`ExtensibleCodeEditor.addStatusItem`, [ADR 0108](0108-code-editor-extensions-and-context-menu.md),
[0141](0141-editor-api-for-language-features.md), [0151](0151-workspace-folders-per-project.md)), so the items stood
in the order their extensions happened to add them, and the bar showed only in the editors that had an item: the
Markdown/AsciiDoc word count with a reading time, the JSON/YAML key path crumbs and schema status, the Python project.
`SourceStatusItem.keepLast()` re-added the schema status to keep it behind the crumbs. Nothing showed the caret
position, the size, the encoding or the line endings of a file, and each editor looked different. The user wants all
text editors to show such information in one place, structured the same way everywhere.

## Decision
- **Three zones, the same in every file editor** (`StatusLine` in `editor-core`, replacing `StatusBar`). Left: the
  caret position, then the *place* items features contribute (where in the text the caret is: the JSON/YAML key path).
  Right: the *source* items features contribute (what the file is or comes from: its schema, its Python project), then
  the core *metrics* at the far right in a fixed order. An item missing for a file type leaves no gap. Extensions
  choose the zone with `addStatusItem(node, zone)`, `StatusZone.PLACE` or `StatusZone.SOURCE` (the default, so items
  added before this decision land on the right); within a zone, items stand in the order added. This amends the
  "status items in add order" of ADR 0108 and 0151: the order holds per zone only.
- **Core metrics**, in this order (`StatusMetric`): caret position `Ln 12, Col 5` (1-based, a tab one column, as Go to
  Line's prefill; a click opens Go to Line as Shortcut+G does and leaves the focus in the text); words `1,234 words`
  (prose files only: plain text and the markup editors' counters); characters `8,020 chars` (the editor's length in
  UTF-16 units, each line break one); lines `412 lines` (as the gutter numbers them); size `4.3 kB` (the live text as
  saving would write it, decimal units, exact bytes in the tooltip); encoding `UTF-8` / `Windows-1252`; line endings
  `LF` / `CRLF`. With a selection, words and characters read `56 of 1,234 words`, `310 of 8,020 chars`. Numbers are
  grouped by the locale (`NumberFormat.getIntegerInstance()`), the caret position's are not (Go to Line takes them as
  typed). Every core item is plugged into the line under its `StatusMetric` key, which fixes its place and its rank
  when the line is too narrow.
- **Words and size** are counted off the FX thread, on one named thread for all editors (`NamedThreads.single(
  "status-line-count")`, made on the first count), 300 ms (`countPause`) after the last change of the text, the
  selection (a caret move without one counts nothing again), the file's encoding or line ending, or the word counter,
  and once when the line is attached; each item takes its place with its first count. The text, selection, format and
  counter are taken on the FX thread; a result is shown only if nothing changed since and the view is not closed
  (`LatestCount`), the pattern of the markup word count (ADR 0206). The words item shows only while the editor has a
  counter: `ExtensibleCodeEditor.setWordCounter(counter): AutoCloseable` (the counter set last wins; closing its handle
  restores the one before, else the default), with `WordCounter` and `WordCountResult` moved from markup-editing into
  editor-core's API; the default is the shared `WordRules` (moved to text-editing) in plain-text editors (no
  highlighter), none in others. The size is counted without encoding the text: UTF-8 bytes per code point, one byte per
  character in Windows-1252, the separator's length per line break, and equals what saving writes (a test compares
  them). A UTF-8 byte order mark stays in the decoded text, so it is saved again and counts three bytes. A character the
  encoding cannot store, which makes saving refuse, counts one byte, the `?` `String.toByteArray` would write. A file
  that is no encoding (read-only) is counted as its text in UTF-8, which the tooltip says. Rounding is half up in whole
  numbers, and a size that would round to 1000 of a unit moves to the next (`1.0 MB`, never `1000 kB`).
- **No time estimate.** The reading time the Markdown and AsciiDoc word count showed (`· 7 min`, 200 words a minute)
  was a silent guess the user did not find useful; it goes, and no listening time comes for Read Aloud.
- **Narrow width:** the zones' items shrink first, down to their minimum widths (a label to an ellipsis, with its full
  text in its tooltip); then metrics drop one at a time: line endings, encoding, lines, size, characters, words, the
  caret position last. The decision is a pure function of the measured widths (`shownMetrics`), taken anew on every
  layout, since the metrics' widths change while typing.
- **Visibility choices:** all metrics show by default. A right-click anywhere on the line (except on an item with a menu
  of its own: the key path crumbs) opens a menu of check items (Caret Position, Words, Characters, Lines, File Size,
  Encoding, Line Endings). The choices are the window service `StatusLineChoices`; `SharedStatusLineChoices` keeps them
  user-wide in `shared.json`, field `statusLine` (`{"hidden": ["LINE_ENDINGS", ...]}`, only the hidden ones; none
  removes the field; unknown names are ignored), read once and written on every change, on the FX thread (a small file,
  as the saved colours). One instance serves every window, so a choice applies at once to every open editor. A view
  without the service keeps choices of its own. A view unsubscribes from the shared choices when it is disposed.
- **Which editors:** every file editor, from the moment its view gets its first host: code and plain-text views, the
  source sides of previews and run views, decrypted confidential files (the metrics reveal nothing). Not the editors
  of `CodeEditors.text` (dialogs, the Databases console, the todo description, tool texts), which have no status
  line at all, nor diff views or terminals. A code view without a host shows the line only while it has items, as the
  status bar did.
- **Embedding:** `CodeEditor.statusLine` is the line; `CodeEditors.open(..., ownStatusLine = false)` leaves it out of
  the editor's bottom so that the embedding view places it (a preview under the whole view, in every mode). One owner,
  never both. `CodeEditor.statusLineCaretShown` hides the caret position, e.g. while a preview shows only its page.
- **Look:** the system font, the former status bar's fill and top border, the metrics a little dimmed (opacity 0.8),
  a faint 1 px divider between two metrics (the look of `.toolbar-divider`, ADR 0207). Only looked-up colours, so no
  dark rules. The stylesheet (`status-line.css`) sits on the line itself, since an embedding view places it outside the
  code view. Nothing in it is focus-traversable; it takes no keys.

## Consequences
- Every file editor is one status-line row taller once it is hosted; tests that click at positions in a code view see
  the text move up by that row.
- The key path crumbs moved to the `PLACE` zone (left, after the caret position); the schema status and the Python
  project stay in `SOURCE`, so `keepLast()` is gone: the zones give the order. The Markdown and AsciiDoc word count
  became the words metric (`WordCountExtension` sets the counter; its own item, stylesheet and reading time are gone).
- Line endings are now convertible from the status line (amends [ADR 0020](0020-editing-and-saving-files.md), which only
  kept them as read, and [ADR 0098](0098-windows-1252-fallback.md), whose conversion the encoding item also offers).
- Not decided here, kept as ideas ([../ideas/status-line.md](../ideas/status-line.md)): a status line under the whole
  of a run view (so it stays in Output-only), an indentation item, a language item, a shared byte-size formatter for
  the existing copies.
- Listed in [../index.md](../index.md).
