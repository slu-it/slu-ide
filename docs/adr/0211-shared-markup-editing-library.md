# 0211. Shared markup editing library

- Status: accepted; amends [0206](0206-markdown-editing-helpers.md); see [0203](0203-editor-modules-per-file-type.md)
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
- Rejected: putting the parts into `editor-intelligence` or `editor-core` (they are about markup documents, not every
  code editor); copying them into the AsciiDoc module (two of each to keep alike).

## Consequences
- The AsciiDoc module gets images, the table popup and the line helpers by implementing `LinkSyntax` and passing its
  predicate; the `LinkSyntax` signature above is what it codes against.
- A change to the image features or the popup shows in both formats; their tests are in one place.
- `markdown-editor` no longer depends on `clipboard-images` for its main code (only `LinkEncodingTest` writes PNGs).
- Listed in [../index.md](../index.md).
