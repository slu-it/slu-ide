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
**Link**, **Image**. The Table button joins the last group once that helper exists; until then it is hidden. The buttons are icon-only, never take the focus (a click leaves it in the text) and have
tooltips that name the key.

## Context menu
After the editor's own items: **Format** with Bold, Italic, Strikethrough, Inline Code, Link, Heading (1 to 6,
Paragraph), Bullet List, Numbered List, Task List, Toggle Task, Quote, Code Block and Horizontal Rule; the keys are
shown next to the items. An **Insert** submenu appears only when it has entries: **Image…**, and **Paste Image…** while
the clipboard holds an image (it takes the image even when text is on the clipboard too).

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
