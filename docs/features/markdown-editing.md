# Markdown editing helpers

The source of Markdown files (`.md`, `.markdown`, `.mdx`, any case), in Source and Split mode, has formatting helpers
([ADR 0206](../adr/0206-markdown-editing-helpers.md)). They are a code editor extension of the window
(`MarkdownEditingContribution`); decrypted (confidential) content does not get them. Every action is the user's own
edit: it marks the file as changed, is one undo step and keeps the caret in view. While the editor is read-only or
locked (Read Aloud) the buttons are disabled, the menus say "(not editable)" and the keys do nothing.

## Toolbar
Items of the preview toolbar, after the table of contents toggle and before Read Aloud's controls, shown in Source and
Split mode and hidden in Preview mode, as groups that wrap together in a narrow view: **Bold, Italic, Strikethrough,
Code** | **Heading** (a drop-down: Heading 1 to 6, Paragraph) | **Bullet List, Numbered List, Task List, Quote** |
**Link**, **Image**, **Table** (opens the Insert Table popup, see [Tables](#tables)). The buttons are icon-only, never
take the focus (a click leaves it in the text) and have tooltips that name the key.

## Context menu
After the editor's own items: **Format** with Bold, Italic, Strikethrough, Inline Code, Link, Heading (1 to 6,
Paragraph), Bullet List, Numbered List, Task List, Toggle Task, Quote, Code Block and Horizontal Rule; the keys are
shown next to the items. An **Insert** submenu appears only when it has entries: **Image…**, **Table…** (the Insert
Table popup at the caret), and **Paste Image…** while the clipboard holds an image (it takes the image even when text
is on the clipboard too). While the caret is in a table a **Table** submenu follows (see [Tables](#tables)). Reformat
File / Reformat Selection come with the format items of the code intelligence.

## Keys
The keys are in [keyboard-shortcuts.md](keyboard-shortcuts.md#markdown-source). On Windows the Shortcut+Alt keys (link,
toggle task, heading levels) are not bound: JavaFX reports AltGr as Ctrl+Alt there, so they would take the characters
AltGr types (`#`, `{`, `@`, `|`). The toolbar and the menus have those actions on every platform, and tooltips and
menus show a key only where it is bound.

## What the actions do
- Inline styles toggle: a selection is wrapped or, when the markers are there already, unwrapped; without a selection
  the word at the caret is used, and without a word `**|**` is inserted. Several lines are handled per line; inline
  code takes a longer backtick run when the text contains backticks.
- Heading level, lists and quote act on all selected lines and toggle off when every line has the style. Toggle Task
  switches `- [ ]` and `- [x]` and turns plain list items and lines into tasks.
- Link makes `[selection](|)`, or `[|]()` without a selection. When the clipboard holds a URL (`http://`, `https://`,
  `mailto:`) it is filled in.
- Pasting a URL over a selected text makes `[selection](url)`. Without a selection, with other text, or when the
  selected text is itself a URL, the editor pastes as usual (the pasted URL replaces the selected one).

## Smart lists
Enter on a bullet, numbered, task or quote line continues it with the same indent and marker (a numbered item gets the
next number, a task continues unchecked); on an empty item it ends the list. Enter with a selection and Shift+Enter are
the editor's own. Tab and Shift+Tab on list items indent or outdent them by one level and renumber; outside lists they
are the editor's own. An open completion popup takes Enter and Tab first. The keys are in
[keyboard-shortcuts.md](keyboard-shortcuts.md#markdown-source).

## Images
- **Insert Image…** (toolbar button or Insert menu) scans the project's image files off the UI thread and opens a
  chooser: **Browse…** first ("Choose a file on disk", a file dialog in the Markdown file's folder with an images
  filter and "All files"), then one row per image, the path from the Markdown file as label and its folder at the
  right, nearest to the Markdown file first (fewest path parts, then fewest `..`, then by path). Typing filters by the
  path. Choosing inserts `![name](relative/path)` at the caret, replacing the selection.
- The scan root is the project folder, or the Markdown file's folder when the file is outside any project. It reads
  names only, takes png, jpg, jpeg, gif, svg, webp, bmp and ico in any case, skips dot folders, `node_modules`,
  `build`, `target`, `out` and `dist`, does not follow symbolic links, and stops at 10,000 images: the chooser's
  placeholder then says "First 10,000 images: none matches". It is a background task (cancel ✕ after 0.5 s).
- **Path form:** relative to the Markdown file's folder with `/`; `%`, `#` and `?` of an existing file's name are written
  `%25`, `%23` and `%3F` (the preview resolves links and images through a URI, which drops a fragment and a query, decodes
  escapes and cannot read a lone `%`); files outside the project get `../` paths (on Windows,
  another drive gets the absolute path). A path with whitespace, parentheses or angle brackets is written as
  `<path>`, which CommonMark allows and the preview resolves unchanged.
- **Pasting an image:** Shortcut+V (and the menu's Paste) with an image and no text on the clipboard opens the
  **Paste Image** dialog: **Name** (default `pasted-<date>-<time>.png`; `.png` is added when missing) and **Folder**
  (relative to the project, **Choose…** picks one). The folder starts as the last one used in this project (project
  data, `markdownEditing.imageFolder`), else the Markdown file's folder; a file outside any project starts in its own
  folder and remembers nothing. A name must be a plain file name (no `/` or `\`, not `.` or `..`, no control
  characters); a taken name is refused in the dialog and nothing is ever overwritten (the file is created with
  `CREATE_NEW`, so a name taken meanwhile is an error message). A missing folder is created. **Save and Insert**
  writes the PNG off the UI thread, then inserts `![name](path)` at the caret and remembers the folder. With text on
  the clipboard too, Shortcut+V pastes the text; **Insert ▸ Paste Image…** forces the image. Errors (an unreadable
  clipboard image, an unwritable folder) show an alert.
- **Dropping files** from Thoreau's explorer onto the source (see the file explorer page for the drag) inserts links at
  the drop point, one per line, and puts the caret behind them: images `![name](path)`, other files `[name.ext](path)`,
  folders `[name](path/)` with a trailing slash. Nothing happens in a read-only or locked editor.

## Link completion
Inside a link or image destination (`](`) completion lists, triggered by typing `(`, `/` or `#`:
- **Paths:** the entries of the typed folder, relative to the Markdown file (`/` at the start is the project root), folders
  first with a trailing `/`, hidden entries left out, at most 500. A name with whitespace, parentheses or angle brackets
  is offered only after a `<` (`](<my notes.md>`), where it is written escaped as in every link.
- **Anchors:** after `#` the headings of this document (its current text), or after `other.md#` those of that file
  (Markdown files up to 1 MiB). The ids are the ones the preview gives its headings (`HeadingAnchorExtension`), with
  `-1` suffixes for duplicates.
- **Where:** the last `](` before the caret on its line, not yet closed (no whitespace or `)` in a plain destination, no
  `>` in a `<` one, no backslash, no scheme such as `http:`), and neither inside an inline code span nor inside fenced
  code. Reference definitions and destinations across lines are not completed. Known limit: fences inside quotes or list
  items and indented code are not recognised (the rule looks at the line and the fences above it, indented by at most
  three spaces), so the completion may also open there.
- Names with `%`, `#` or `?` are offered with those characters escaped as above, and the typed escapes are understood.

## Tables
GitHub-flavoured tables, recognised as the preview recognises them (commonmark's tables, so fenced and indented code,
HTML blocks and under-indented list lines are never tables). Tables in quotes and list items keep their `> ` and
indentation. Typing never moves text: a table is aligned only by the keys, the Table menu and Reformat below, each as
one undo step together with the caret move.
- **Keys:** Tab selects the next cell's text (Tab in the last cell adds a row), Shift+Tab the previous one's, Enter adds
  a row below and moves into it. With a selection they act at its end (where Tab leaves the caret after selecting a
  cell), but only while the selection lies inside one table; a selection that reaches out of a table, and a caret
  outside one, leave the keys to the lists and the editor. Enter at the very start of the header line is the editor's:
  it pushes the table down (a way to write above a table at the top of the file). Shift+Enter is the editor's plain new
  line everywhere, the way out of a table. An open completion takes Tab and Enter first. Keys in
  [keyboard-shortcuts.md](keyboard-shortcuts.md#markdown-source).
- **Table submenu** of the context menu, only while the caret is in a table: Insert Row Above, Insert Row Below,
  Insert Column Left, Insert Column Right, Delete Row, Delete Column, Align Column (Left, Center, Right), Sort by Column
  (Ascending, Descending; the header stays on top, numbers before text, empty cells last) and Format Table. Delete Row
  is disabled on the header and the delimiter row ("Delete Row (header)"), Delete Column on a table of one column
  ("Delete Column (only column)"); while the editor cannot be edited the submenu is "Table (not editable)". Format
  Table, Align Column and Sort by Column keep the caret at its place in its cell's text (moving it is not their point;
  in the delimiter row it goes into the header cell); the others move it into the row or column they made or to the
  one now at the place of a deleted one.
- **Insert Table popup** (the toolbar's Table button, below it; Insert → Table…, at the caret, or inside the text
  area's top left corner when the caret is out of view; a fill a little brighter than the panes): a grid of 10 × 10
  squares with the size picked, "3 × 2" (columns × body rows, the header row comes on top), which it starts with. It
  takes the focus: the arrow keys change the size (Right/Left the columns, Down/Up the rows, 1 to 10), the pointer
  picks the size up to the square it is on; Enter or a click inserts the table, Escape, a press outside, or the window
  moving, minimizing or losing the focus close it without. Either way the editor gets the focus back. The table has
  `Column N` headers, the first selected; it takes a blank caret line's place, else goes below the caret's line (below
  the table when the caret is in one), with blank lines around it. It does not open while the editor cannot be edited.
- **Reformat File / Reformat Selection** (Shortcut+Alt+L, the Code menu, the context menu) align every table of the
  file, or those the selection touches; text outside tables is kept. A caret in an aligned table keeps its place in
  its cell's text (clamped to the text: in the padding it goes to the nearer end), elsewhere it moves with the text;
  "Already formatted" when nothing changes. Markdown offers neither Minify nor Sort Keys.
- **Alignment:** each column as wide as its widest cell (at least 3), the delimiter row's colons kept, cells padded by
  their column's alignment. Widths count East Asian wide and fullwidth characters and emoji as 2 columns and combining
  marks as 0; a known limit: an emoji sequence joined by zero-width joiners counts as the sum of its parts, so such a
  cell looks wider than its neighbours in a terminal font. Rows with more cells than the header widen the table with
  empty header cells so that no text is lost (the preview drops those cells); shorter rows are padded. Only an escaped
  `\|` is no cell separator, as on GitHub: a pipe inside a code span separates cells.
