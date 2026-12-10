# AsciiDoc editing helpers

The source of AsciiDoc files (`.adoc`, `.asciidoc`, any case), in Source and Split mode, has formatting helpers
([ADR 0212](../adr/0212-asciidoc-editing-helpers.md)), the same as [Markdown's](markdown-editing.md). They are a code
editor extension of the window (`AsciidocEditingContribution`); decrypted (confidential) content does not get them.
Every action is the user's own edit: it marks the file as changed and is one undo step. While the editor is read-only
or locked (Read Aloud) the buttons are disabled, the menus say "(not editable)" and the keys do nothing.

## Toolbar
A group of the preview toolbar (ADR 0207), shown in Source and Split mode and hidden in Preview mode, of four
subgroups: **Bold, Italic, Strikethrough, Monospace** | **Section** (a drop-down: Document Title, Section Level 1 to
5, Paragraph) | **Bullet List, Numbered List, Checklist, Quote** | **Link**, **Image**, **Table**. Image and Table show
only while the packages that add them are there. The buttons are icon-only, never take the focus and have tooltips that
name the key. When the toolbar is too narrow the group shrinks to one **Format** drop-down with the same items and
their keys.

## Context menu
After the editor's own items: **Format** with Bold, Italic, Strikethrough, Monospace, Section (Document Title, Section
Level 1 to 5, Paragraph), Bullet List, Numbered List, Checklist, Toggle Checklist, Quote, Link, Code Block and
Horizontal Rule; the keys are shown next to the items. **Insert** with Admonition (Note, Tip, Important, Warning,
Caution), **Source Block…** (asks for the language; Cancel inserts nothing), Sidebar and Example.

## Keys
In [keyboard-shortcuts.md](keyboard-shortcuts.md#asciidoc-source). On Windows the Shortcut+Alt keys are not bound
(AltGr is Ctrl+Alt there); the toolbar and menus have those actions everywhere.

## What the actions do
- **Marks** `*bold*`, `_italic_`, `` `mono` ``, `[.line-through]#strike#`. Where Asciidoctor reads a single mark the single
  form, elsewhere the doubled one (`a**b**c`, `a[.line-through]##b##c`). A single mark cannot open after a word
  character (a letter, digit or `_`) or `;` `:` `}`, nor close before a word character; monospace also not after or
  before `"` `'` `` ` ``, and the strikethrough not after `&` (``the "foo" key`` gets ``` ``foo`` ``` in monospace,
  `*foo*` in bold). A selection that is marked already (marks inside or just outside it, read as marks by that rule)
  loses them; without a selection the word at the caret is used, without a word an empty pair is
  inserted. Several lines are marked per line, skipping blank lines, section markers, list markers, the delimiter lines of
  blocks and the lines inside verbatim blocks (`----`, `....`, `++++`, `////`); a caret on such a line changes
  nothing.
- **Sections:** `=` is the document title, Section Level 1 to 5 is `==` to `======`, Paragraph removes the marker; the
  same level again makes a paragraph. Lines with the `#` marker are converted too.
- **Lists:** `* `, `. `, `* [ ] ` on the selected lines, toggled off when all have it; a line with another marker
  switches. Toggle Checklist flips `[ ]` and `[x]` (`[*]` counts as checked, `[X]` is no box) and makes plain lines
  and list items checklist items; a numbered item becomes a bullet one, as Asciidoctor reads boxes only in unordered
  lists. A delimiter run such as `****` is no list marker.
- **Blocks:** Quote `____`, Code Block `----`, Source Block `[source,lang]` + `----` (`[source]` without a language),
  Admonition `[NOTE]` + `====`, Sidebar `****`, Example `====` around the selected lines, each on its own lines with a
  blank line before and after; with nothing selected an empty block with the caret in it. When the selected lines hold a
  run of the same character as long as the delimiter, or the block is inserted inside an open one, the delimiter is
  one longer than the longest (`=====` around a `====` block), as Asciidoctor closes a block at the first equal line.
  Quote again on lines enclosed by two equal `_` lines, the upper one opening a block, removes them. Horizontal Rule is a `'''` line.
- **Link:** `url[selection]` when the clipboard holds a URL, else `link:[selection]` with the caret after `link:`; a
  selected URL becomes `url[]` with the caret in the brackets. A `]` in the text is escaped.
- Pasting a URL over a selected text makes `url[selection]` (not when the selection is itself a URL).

## Smart lists
Not built yet.

## Images
Not built yet.

## Tables
Not built yet.

## Link completion
Not built yet.

## Checks
Not built yet.

## Word count
Not built yet.

## Known limits
Titles underlined on a second line are not converted. There are no smart lists, images or tables yet. Italic on a
word right after `_` (`a_word`) writes `a___word__`, which Asciidoctor reads as italic `_word`.
