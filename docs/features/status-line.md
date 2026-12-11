# Status line

**Module:** `editor-core` (`code/StatusLine.kt`, `code/StatusLineItems.kt`, `StatusLineChoices.kt`); decision in
[ADR 0213](../adr/0213-status-line-of-text-editors.md).

Every file editor shows a status line below its text, built the same way in every editor:

- **Left:** the caret position, then what features say about the place of the caret (the JSON/YAML key path).
- **Right:** what features say about the file (its schema, its Python project), then the metrics at the far right, in
  this order: words, characters, lines, size, encoding, line endings. A metric that does not apply to a file (words in
  a code file) leaves no gap. Faint dividers stand between the metrics, which are a little dimmed.

## Items
- **Caret position** `Ln 12, Col 5`: line and column, both from 1; a tab counts as one column, as in Go to Line.
  A click on it opens **Go to Line**, as Shortcut+G does, with the caret's position filled in; afterwards the text has
  the focus.
- **Words** `1,234 words` (`1 word`): in plain-text files and in Markdown and AsciiDoc sources (which skip their
  markup); code and data files show no words. With a selection: `56 of 1,234 words`. No reading time.
- **Characters** `8,020 chars` (`1 char`): the length of the text in the editor, each line break counting as one
  character (UTF-16 units, so an emoji counts as two). With a selection: `310 of 8,020 chars`.
- **Lines** `412 lines` (`1 line`): as the gutter numbers them; a file ending in a line break has an empty last line.
- **Size** `4.3 kB`: the text as saving would write it, in the file's encoding and line endings, in decimal units (B,
  kB, MB, GB, one decimal below 100); the tooltip has the exact bytes, `4,321 bytes`. It follows unsaved edits.
- **Encoding** `UTF-8` or `Windows-1252`; a file that is neither reads `Invalid UTF-8` (tooltip: it is shown
  read-only) and is read-only. A click on `Windows-1252` opens a menu with Convert to UTF-8, as the banner's button
  does (disabled while the view is locked read-only); on `UTF-8` and `Invalid UTF-8` a click does nothing. The item
  follows the file after a conversion, a save and a reload; the banner stays.
- **Line endings** `LF`, `CRLF` (or `CR`). A click opens a menu with the one conversion, to CRLF on an LF file, else
  to LF (disabled while the view is read-only, an invalid file too); the editor has unsaved changes until saved, the
  item shows the new ending at once and saving writes it. Undo does not revert it; a move keeps it; reading the file
  again from disk drops a conversion not yet saved. A file without a line break keeps the ending it was read or saved with.

Numbers are grouped as the system's locale does (`8,020`, `8.020`); the caret position's are not.

So far the caret position, characters, lines, encoding and line endings are shown; words and size come next
(ADR 0213), as does the key path's move to the left (until then it shows on the right, before the schema).

## Narrow editors
When the line is too narrow, the features' items shrink first, ending in `…` (their tooltips keep the full text).
Then metrics drop one at a time: line endings, encoding, lines, size, characters, words, and the caret position last.
They come back as the editor gets wider.

## Choosing what shows
A right-click anywhere on the status line opens a menu of check items: Caret Position, Words, Characters, Lines, File
Size, Encoding, Line Endings. Unchecking one hides it in every open editor of every window at once. The choice is
remembered user-wide in the field `statusLine` of `~/.sluide/shared.json` (`{"hidden": ["LINE_ENDINGS"]}`; only the
hidden ones are written).

## Which editors
Every editor of a file: code and plain-text files, the source side of previews (Markdown, AsciiDoc, HTML, ...) and of
run views (shell scripts, Gradle, Docker), decrypted files. A preview view (`PreviewFileView`: Markdown,
AsciiDoc, JSON, YAML, XML, HTML, SVG, ...) shows its source's line under the whole view, spanning source and preview,
in every mode; in Preview mode the caret position is hidden (`statusLineCaretShown`) and the other metrics stay. Not
the text fields of dialogs and tools (the Databases console, a todo's description, Read Aloud, Translate),
side-by-side diffs or terminals. Nothing in the line takes the focus or keys.

## Known limits
- The caret position's columns count UTF-16 units: a character outside the Basic Multilingual Plane (an emoji) counts
  as two columns, as in Go to Line.
