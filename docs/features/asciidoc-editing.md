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
  blocks and the lines inside verbatim blocks (`----`, `....`, `++++`, `////`, or a fence of three backticks); a caret on such a line changes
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
Enter, Tab and Shift+Tab on the items of lists (`AsciidocListKeys`; the table keys are asked first, then the list's, and
a key neither takes is the editor's own). Items are `*` to `*****`, `-`, `.` to `.....` and explicit numbers (`1.`),
`*` and `-` items with their checklist box (`[ ]`, `[x]`, `[*]`), optionally indented.
- **Enter** with the caret behind the marker (and box) and the item's text start: a new item below with the same marker
  and gap, taking the text behind the caret; a checklist item gets an unchecked `[ ] `, an explicit number the next
  one (the items after it are not renumbered). On an empty item (marker and box only) Enter empties the line: the list
  ends. With the caret before or inside the marker, at the start of the text, with a selection, on a line that is no
  item or inside a verbatim block (`----`, `....`, `++++`, `////`, or a fence of three backticks) it is the editor's Enter.
- **Tab / Shift+Tab** on the items a selection or the caret touches: one level deeper or shallower by marker length
  (`*` to `**`, `.` to `..`; `-` deepens to `**` and a number to `..`; at most level 5), with the deeper items below
  moving along (text lines, an indented literal paragraph and a block that a `+` line continues stay with the item).
  Asciidoctor nests by marker, not by length, so Shift+Tab to level 1 writes the marker of the nearest level-1 item
  above (`1.` above gives the next number, `-` gives `-`), or `*` or `.` without one. An item goes at most one level
  deeper than the item above it, and Shift+Tab at level 1 does nothing; the key is consumed then. A delimited block
  ends the list unless the line above its opening delimiter is `+`, which attaches it (a list inside an attached
  block is its own list and does not move along). On lines without an item the key is the editor's
  own.

## Images
Insert Image… (Insert menu, toolbar Image button), Paste Image (Shortcut+V with an image and no text) and drops of
explorer entries onto the source work as in Markdown, through markup-editing's `ImageSupport` and
`ImageEditorExtension` (ADR 0211; the remembered image folder is the same). `AsciidocLinkSyntax` writes:
- an image as `image::path[name]` on a line of its own, `image:path[name]` inside text;
- an `.adoc` or `.asciidoc` file as `xref:path[name]`, any other file as `link:path[name]`, a folder as
  `link:path/[name]`.

The path is relative to the document (`/` on every OS, `..` where it goes up). Link and inline image targets go
through Asciidoctor's quotes, replacements and attribute substitutions (`don't`, `a--b`, `__init__`, `x^2^`, `{empty}`,
`#` and `?` as fragment and query), so every character is percent-encoded as UTF-8 except letters, digits, `/`, a `.`
before a letter or digit (Asciidoctor only replaces `...`; an encoded extension dot would turn an xref into an in-page
anchor) and a `-` or `_` between two letters or digits; a target that starts with `%` gets `./` before it (an xref
target must start with a word character). A label of letters, digits, spaces and a `.`, `-` or `_` between two letters
or digits is written as it is; any other is written between `++` (passthrough). A label with `+` falls back to the
escaped form, and so does an inline image label with `"`: in a link `]` is `\]` and a text with `=` is quoted, in an
image's alt text `]` and `"` are the character references `&#93;` and `&quot;` and a text with `,` or `=` is quoted.
The image block always takes the escaped form (its attribute list ignores passthroughs, and it does not unescape
`\]`). Each form is proven against the real engine in `AsciidocLinkSyntaxTest`.

## Tables
Tables are the `|===` … `|===` blocks, optionally under attribute lines (`[%header,cols="3*"]`, `.Title`). They are
read in both forms, a cell per line (`| a` lines, a blank line between rows) and a row per line (`| a | b`): the cells
in text order are cut into rows of the column count, which is the `cols` attribute's (`3*`, a plain `3`, or the length
of a list such as `1,2a,^1`; a blank `cols` or a count of 0 counts as none), else the number of cells on the first
line. A cell without a style letter of its own takes its column's from `cols` (`3a`, `2*l`). The header is `%header`
or `options="header"`, or the implicit header: a non-blank line right behind the fence followed by a blank line, when
the next line that is not blank or a `//` comment starts a cell (the cell count does not matter, as in Asciidoctor). A
cell goes on in the following lines until the next `|`; `\|` is an escaped pipe; cell specs (`a|`, `^.^|`) are read
and kept.

- **Tab / Shift+Tab** select the next / previous cell's text in either form; Tab in the last cell adds a row and selects
  its first cell. **Enter** in a cell adds an empty row below and moves into its first cell (not on the fence lines, and not on a list item inside an `a` cell, its own spec or its column's: that is the list's Enter).
  Elsewhere the keys are the lists' and the editor's. A table inside a cell (`!===`) is left alone: no key or edit acts
  in it.
- **Table submenu** of the context menu (while the caret is in a cell): Insert Row Above / Below, Insert Column Left /
  Right, Delete Row, Delete Column, Sort by Column ▸ Ascending / Descending (body rows by that column, numbers first,
  then text ignoring case, empty cells last; the header stays) and Format Table. The header row cannot be deleted or
  have a row inserted above it; the only row and the only column cannot be deleted.
- **The normalised form** is what every structural edit and Format Table write: the attribute lines kept, `cols`
  updated (`N*` gets the new N, a list gets or loses the entry of the inserted or deleted column; a table without
  `cols`, or with one that gives no column, gets `N*`, as the cell per line form needs it), `%header` added when the
  header was implicit, `%noheader` added to a one-column table of several rows without a header (its blank lines would
  read as an implicit header), `|===`, one `| cell` per line, a blank line between rows, `|===`. Cell text is kept as
  written (`\|` and continuation lines too).
- **Reformat File / Selection** (Shortcut+Alt+L, Code menu) writes the tables of the file, or those the selection
  touches, in the normalised form; tables that are read-only are left as they are.
- **Insert Table** (toolbar Table button, Insert ▸ Table…): the size popup, then `[%header,cols="N*"]` and a header
  row of empty cells above the body rows at the caret, on its own lines with blank lines around it, the caret in the
  first header cell.

## Link completion
Typing `:`, `/`, `#` or `<` inside the target of a link macro opens a completion (Enter and Tab take an item, as in
other completion popups). It works in the source of `.adoc` and `.asciidoc` files, not on a comment line (`//`, but
`///` is none), not inside a listing (`----`), literal (`....`), passthrough (`++++`) or comment (`////`) block or a fence of three backticks, not in
an indented literal paragraph and not inside `pass:[...]` or `+...+`.
- **Paths** after `xref:`, `include::`, `image::`, `image:` and `link:` (up to the `[`): the entries of the typed
  folder, relative to the document's folder, folders first with a `/` (they keep completing), hidden entries left out,
  at most 500. An image's target is relative to the document's `:imagesdir:` (from the conversion; a URL there gives
  no items). `include::` lists only what the preview's root allows (inside the project folder, or the file's folder
  outside a project; a link out of it is not followed), as `RootIncludes` reads. The block macros `include::` and
  `image::` count at the line's start. A name is inserted so that Asciidoctor reads it back as written: every character
  but letters and digits, `/`, a `.` before a letter or digit and a `-` or `_` between two of them is percent-encoded
  (`my%20notes.adoc`, `notes%20%281%29.adoc`, `don%27t`), and a result starting with `%` gets `./` (`./%2Dx.adoc`).
  A typed escape names the folder, and then the labels are shown in their written form too. A path needs the engine
  only for an image (its `imagesdir`).
- **Anchors** after `<<` and `xref:#` (the ids of this text) and after `xref:file.adoc#` (the ids of that AsciiDoc
  file: a regular UTF-8 file of up to 1 MiB whose real path is inside the root). The ids are those of Asciidoctor's
  catalog from a conversion of the text (`AsciidocResult.anchors`): explicit ones (`[[id]]`, `[#id]`, `anchor:`) and
  the ids Asciidoctor gives sections without one (`_first_section`). The engine starts on the first use; the wait for it
  ends 2 s after the request, then there are no items.

## Checks
The source is checked in the background with the editor's other in-process checks ([ADR 0212](../adr/0212-asciidoc-editing-helpers.md);
hover name "AsciiDoc"):
- **Asciidoctor's own problems** (warnings and errors of the conversion, an include that is missing, outside the
  project or too big) over the whole line they name, code `asciidoctor`; one that names no line sits on the first.
- **`broken-link`** (warning) over the target of a `link:`, `image:` or `image::` that names a local file that does not
  exist (an image's relative to `:imagesdir:`), and of an `xref:` that names a file as Asciidoctor reads it: with a
  `#` the path before it (`xref:other#a` is `other.adoc`), without one only a name with an extension (`xref:other`
  is an id, which Asciidoctor reports itself). Only macros Asciidoctor renders as a link or image count (also
  `xlink:`); text in a listing, an indented literal paragraph, `+...+` or `pass:[...]` does not. URLs, targets with an
  attribute reference (`{…}`) and `link:#id` are skipped, and so is every target whose path lies outside the project
  root: it is not looked up at all (an absolute path or `//host/share` would make the system contact a host).
- **`broken-anchor`** (warning) from the `#` of an `xref:file.adoc#id` whose file has no such id; the file is converted
  under the same root (only a regular UTF-8 file of up to 1 MiB inside the root, never one behind a link out of it);
  the file's own name is checked against the editor's text.
- Internal references (`<<id>>`, `xref:#id`) are not checked by us: Asciidoctor reports them itself.

## Word count
The words metric of the status line ([status-line.md](status-line.md)) shows "N words" for `.adoc` and `.asciidoc`
files, or "S of N words" with a selection, counted by `AsciidocWordCounter` as for Markdown (no reading time). It counts what Asciidoctor shows as prose: the text of titles, block titles, paragraphs, list
items, table cells, the labels of links, URL macros and `<<id,label>>` references, and the first attribute (the alt text) of an
image. Not counted are listing, literal, passthrough, comment and stem blocks, fences, source paragraphs, indented
literal paragraphs, comments, attribute entries and lines, directives, the author and revision lines under the document
title, list markers, section markers, admonition labels, cell specs, anchors, `{name}` references, URLs and the targets
and options of macros. A mark that pairs, as the highlighter pairs it (`**bold**ing`, `*bold*`), is removed and the word
goes on; a mark that pairs with none is text and ends the word (`snake_case_name` is three words, `a*b`, `a__b`, `2^10`
and `x~y` two). Marks pair across the lines of a paragraph or list item, but not from one list item, table cell, title
or block to the next; a list marker (or callout `<1>`) inside a paragraph is text, as in Asciidoctor. A role before a
mark (`[.role]#text#`) goes with it; one whose mark does not pair is text, as Asciidoctor shows it. A selection is
counted as a text of its own, so a selection inside a listing counts its words. The counter is `AsciidocWordCounter`
(lines) and `AsciidocInlineWords` (inline text).

## Known limits
Titles underlined on a second line are not converted. A table with cell spans (`2+|`, `.2+|`) or duplications (`3*|`)
is read-only for the structural edits, Format Table and Enter (Tab still moves between its cells in text order), and
so is a table with an incomplete last row (Asciidoctor drops it) or with `format=` or `separator=` (the menu says
why). There is no column alignment: the normalised form is a cell per line. Tables nested in a cell (`!===`) are left
alone; `,===` and `:===` (CSV and DSV) tables are not read as tables. An unclosed table is none. An `a` or `l` cell
whose text starts on the line after its `|` is written back with the `|` alone on its line, the text with its
indentation.
Smart lists know no lettered or Roman
items, `.` items have no checkbox, and an explicit number is not renumbered after a new item (Asciidoctor renumbers a
list itself in the output). A `-` item directly under a `*` item counts as level 1 for Tab, while Asciidoctor nests it.
Italic on a word right after `_` (`a_word`) writes `a___word__`, which Asciidoctor reads as italic `_word`.
The word count (above) does not count what Asciidoctor adds or builds: `<<id>>` without a label counts nothing, where
Asciidoctor shows the title of its target; block macros other than `image::` count nothing (their options are no prose);
the content of an `a|` table cell counts as prose, not as AsciiDoc, and so does the content of `stem:[...]` and
`pass:[...]`; an author line is any line under the title, a revision line any line after it that does not start with
`:`, and the header ends after the revision line.
