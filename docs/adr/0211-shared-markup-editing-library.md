# 0211. Shared markup editing library

- Status: accepted; amends [0206](0206-markdown-editing-helpers.md); amended by [0213](0213-status-line-of-text-editors.md) (the word count is the status line's words metric: no status item, label or reading time); see [0203](0203-editor-modules-per-file-type.md)
- Date: 2026-12-09

## Context
AsciiDoc gets the editing helpers Markdown has ([ADR 0206](0206-markdown-editing-helpers.md)): formatting actions,
images (chooser, paste, drops), the Insert Table popup. Much of Markdown's code for them knows nothing of Markdown's
syntax, but it lives in the type module `markdown-editor`, and a type module never depends on another type module
([ADR 0203](0203-editor-modules-per-file-type.md), "Module rules"). Copying the code into the AsciiDoc module would
leave two image choosers, two paste dialogs and two popups to keep alike.

## Decision
The syntax-neutral parts move into a new editors library `markup-editing` (`modules/editors/markup-editing`, package
`dev.sluide.editors.markupediting`), which `markdown-editor` uses (`implementation`: none of Markdown's public
signatures has its types) and the AsciiDoc module will use. Markdown behaves exactly as before: same texts, keys, CSS
classes and project-data key.

- **What moved** (root package = API, public; the rest `internal`):
  - `EditingTarget` with `EditorTarget`, its adapter over an `ExtensibleCodeEditor`, `TextChange` and the document
    line helpers (`DocLine`, `splitLines`, `lineIndexAt`, `touchedLines`, `targetLines`, `mapOffset`, `lineEdits`,
    `lineChange`, `columns`). Markdown's line parsing (`parseLine`, quotes, list markers, fences) stays in
    `markdown-editor`.
  - The Windows AltGr rule as `EditingKeys.isBound`, `shownKey` and `runsOnWindows`; Markdown's key table stays.
  - `systemClipboardText`, the clipboard's plain text that the paste of a URL over a selection reads.
  - `relativePath`, the `/` path from the document's folder.
  - The image features: `ImageSupport` (public, with one public constructor over the project data, the background
    tasks and the two executors the caller owns; the constructor with the seams is `internal`) and
    `ImageEditorExtension` (public); in `images` the chooser rows and project scan, the paste dialog
    (`paste-image.css` at `/dev/sluide/editors/markupediting/images/`), the paste target and save, the remembered
    folder, `TaskBackground`, the drop links.
  - The Insert Table popup as a size picker: `showInsertTablePopup(editor, anchor, insert)` calls
    `insert(columns, bodyRows)` after it closed on Enter or a click; `tables` holds the popup and `TableSize`, and
    `insert-table.css` is at `/dev/sluide/editors/markupediting/`. Markdown's hook inserts `newTable` at the caret.
- **`LinkSyntax`:** what the image features write comes from the format, so that each escapes paths its own way:

  ```kotlin
  interface LinkSyntax {
      fun image(name: String, file: Path, fromFolder: Path, block: Boolean): String
      fun fileLink(name: String, file: Path, fromFolder: Path): String
      fun folderLink(name: String, folder: Path, fromFolder: Path): String
  }
  ```

  The library picks the label (an image's file name without its last extension, a leading-dot name kept; a file's or
  folder's name) and the kind: a dropped folder is a `folderLink`, a dropped image (by extension) an `image`, any
  other file a `fileLink`, one per line. Targets and `fromFolder` (the document's folder) are absolute and
  normalized; the format makes the path relative (`relativePath`) and escapes it. `block` tells whether the image has
  its line to itself: nothing but whitespace before the selection's start and after its end on their lines (Insert
  Image…, Paste Image), or on the line of the drop offset (every image of a drop gets the same flag). AsciiDoc writes
  `image::` there and `image:` elsewhere; `MarkdownLinkSyntax` ignores it and writes what `linkText` wrote before.
- **Applies to:** `ImageEditorExtension(images, appliesTo, syntax)` attaches to the editors whose file `appliesTo`
  takes (Markdown: `isMarkdownSource`), never to confidential content.
- **One remembered image folder:** the project-data key stays `markdownEditing.imageFolder`. Every markup format reads
  and writes it, so an image pasted in AsciiDoc goes where the last one pasted in Markdown went. Renaming the key would
  have lost the folders users have; a key per format would ask twice for the same `images/` folder.
- **Tests:** the moved tests went with their code. Where they asserted Markdown's text, the library's tests use a
  `TestLinkSyntax` of Markdown's shape without escaping and record its calls; Markdown's escaping and labels are
  `LinksTest`'s, its wiring (predicate, syntax, popup hook) the contribution's and the Markdown view's tests. The
  marked-text notation (`parseMarked`, `checkChange`) and `RecordingEditor` are the library's test fixtures, which
  `markdown-editor`'s tests use.
- **Word count (second step; amended by 0213: the extension no longer adds a status item, label or stylesheet, it sets
  the format's counter on the editor, `setWordCounter`; the debounce, executor, thread name and format parameters and
  `wordCountLabel` with the reading time are gone, `WordCounter` and `WordCountResult` moved to `editor-core` and
  `WordRules` to `text-editing`):**
  `WordCountExtension`, the status item with its stylesheet (`word-count.css`, style
  class and label id `word-count-status` unchanged), and `WordRules` (what a word is) moved to the library; the format
  supplies which text counts (frozen signatures, as of that step):

  ```kotlin
  fun interface WordCounter { fun count(text: String, selection: IndexRange): WordCountResult }
  data class WordCountResult(val words: Int, val selected: Int?)   // selected null without a selection
  class WordCountExtension(
      appliesTo: (Path) -> Boolean, counter: WordCounter, threadName: String,
      debounce: Duration = 300.milliseconds, executor: Executor = NamedThreads.single(threadName),
      format: () -> NumberFormat = { NumberFormat.getIntegerInstance() },
  ) : CodeEditorExtension
  object WordRules { fun count(text: CharSequence): Int }
  fun wordCountLabel(result: WordCountResult, format: NumberFormat = NumberFormat.getIntegerInstance()): String
  ```

  The counter runs off the FX thread. `WordRules.count` takes the text that counts, a space where something ends a word:
  Markdown's `MarkdownWordCounter` walks the commonmark tree, joins the counting text nodes (emphasis continues a word,
  so `**bold**ing` is one) and hands the result to `WordRules`; no further hook is needed. Markdown's wiring stays
  `WordCountExtension({ isMarkdownSource(...) }, MarkdownWordCounter, "markdown-word-count")`. The label (with the
  reading time at 200 words a minute) is the library's.
- **Folder listing (third step):** the file-system part of path completion moved:

  ```kotlin
  const val MAX_PATH_ITEMS = 500
  data class FolderEntry(val name: String, val directory: Boolean)
  fun listFolder(folder: Path, prefix: String, accept: (name: String) -> Boolean = { true }): List<FolderEntry>
  ```

  Entries whose name starts with `prefix` (ignoring case); hidden (leading dot) and line-break names and those
  `accept` refuses left out; folders first, then by name ignoring case, then exact; at most 500; empty when the folder
  is missing or unreadable; names only, off the FX thread. Markdown's `pathCompletions` keeps the context parsing,
  decoding, `/`-root, the bracketed rule (its `accept`), labels and escaping.
- **Editing keys and toolbar plumbing (amendment, [0212](0212-asciidoc-editing-helpers.md)):** `isUrl` (what a pasted
  link may be), `EditingKeyCombos` (bold, italic, strikethrough, code, link, toggle task and `heading(level)`; each
  format binds them to its own actions) and the toolbar and menu plumbing (`FormatToolbar` with `ToolbarSpec`,
  `SectionSpec` and `SectionEntry`, `FormatRow`, `editingSubmenu`, `editingMenuItem`) moved to the library; Markdown's
  `MarkdownKeys`, `MarkdownToolbar` and `MarkdownMenus` keep their texts, ids and style classes and only give specs.
- Rejected: putting the parts into `editor-intelligence` or `editor-core` (they are about markup documents, not every
  code editor); copying them into the AsciiDoc module (two of each to keep alike).

## Reading another file
`readSmallText(path, maxBytes)` (moved from `markdown-editor`'s `readMarkdownText`, which now calls it with 1 MiB)
reads the text of a file a link names, for ids and headings: a regular file only (a named pipe would block), at most
`maxBytes`, strictly UTF-8; null otherwise. The AsciiDoc link completion and checks use it as well (ADR 0212).

## Consequences
- The AsciiDoc module gets images, the table popup and the line helpers by implementing `LinkSyntax` and passing its
  predicate; the `LinkSyntax` signature above is what it codes against.
- A change to the image features or the popup shows in both formats; their tests are in one place.
- `markdown-editor` no longer depends on `clipboard-images` for its main code (only `LinkEncodingTest` writes PNGs).
- Listed in [../index.md](../index.md).
