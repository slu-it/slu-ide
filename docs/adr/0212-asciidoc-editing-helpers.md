# 0212. AsciiDoc editing helpers

- Status: accepted; amends [0211](0211-shared-markup-editing-library.md); follows [0206](0206-markdown-editing-helpers.md)
- Date: 2026-12-10

## Context
The source of AsciiDoc files gets what Markdown's has ([ADR 0206](0206-markdown-editing-helpers.md)): a formatting
toolbar, Format and Insert menus, keys and links. The syntax differs (marks, titles, lists, delimited blocks), the
shape does not, and later packages add lists, images, tables, link completion and the word count one by one.

## Decision
- **Where:** `AsciidocEditingContribution` (an `IntelligenceContribution`, window scope) adds `AsciidocEditingExtension`
  to the window's code editors; it applies to `.adoc` and `.asciidoc` in any case (`isAsciidocSource`), never to
  confidential content. Its suffixes and Markdown's are disjoint, so the two extensions never both apply.
  Package `dev.sluide.editors.asciidoc.editing`; pure functions (`InlineStyles`, `BlockStyles`, `DelimitedBlocks`,
  `Links`) over `TextChange`, `AsciidocActions` over `EditingTarget`, `AsciidocKeys`, `AsciidocToolbar`,
  `AsciidocMenus`.
- **Inline marks follow the highlighter.** Bold `*`, italic `_`, monospace `` ` ``, strikethrough `[.line-through]#…#`.
  The constrained (single) form is written where Asciidoctor reads a single mark, and the unconstrained (doubled)
  form elsewhere. The rule is per mark (`InlineStyle.readsSingle`, the opening and closing conditions of
  `AsciidocInlines` and of Asciidoctor's `QUOTE_SUBS`): a single mark cannot open after a word character (a letter,
  digit or `_`) or after `;` `:` `}`, and cannot close before a word character; monospace also cannot open after, or
  close before, `"` `'` `` ` ``, and strikethrough cannot open after `&` (with the `[.line-through]` prefix the
  character before the `[` counts). So `the "foo" key` gets `*foo*` but ``` ``foo`` ``` in quotes. A parameterized
  test runs every written form through the real highlighter. Toggling off takes the doubled form before the single
  one, and a single mark counts as marked only where Asciidoctor would read it as one (`my_var_name` has no italic
  `var`). Several lines are marked per line, never across a blank line, outside a section marker and a list marker with
  its checkbox, and not on a block's delimiter lines nor inside a verbatim block (`----`, `....`, `++++`, `////`).
- **Titles:** `=` to `======` (level n of a section is n+1 `=`), also the `#` form; a title is replaced, a paragraph
  has none; the same level again makes a paragraph, as Markdown's `setHeading`. Underlined (two-line) titles are not
  converted. **Lists:** `* `, `. `, `* [ ] ` toggled on the selected lines; nesting of a `*` or `.` run is kept. A
  run such as `****` or `....` alone on a line is a delimiter, no list marker. Asciidoctor reads boxes only in
  unordered lists, so Toggle Checklist turns a numbered item into a bullet one; `[ ]`, `[x]` and `[*]` are boxes,
  `[X]` is not. **Blocks:** `____`, `----`, `****`, `====` (and `[source,lang]`, `[NOTE]` above) around the selected
  lines with a blank line before and after unless there is one (document start and end count), the selection on the
  content. With nothing selected the block is empty on the caret's blank line, else behind the caret's line.
  Asciidoctor closes a block at the first line equal to its delimiter, so when the selected lines hold a run of the
  same character at least as long, or the block is inserted inside an open block of that character, the delimiter is
  one longer than the longest (`=====` around a `====` block); Quote off recognises any such equal pair.
- **Links:** `url[text]` with a URL on the clipboard, else `link:[text]` with the caret after `link:`, where the
  path completion of a later package offers paths; a selected URL becomes `url[]`; `]` in the text is `\]`.
- **Keys** (through `EditingKeys.isBound`, so Shortcut+Alt keys stay unbound on Windows): Shortcut+B, I, Shift+X, E,
  Alt+K, Alt+T, Alt+1 to 5 (levels 1 to 5) and Alt+0; Shortcut+Alt+6 is not bound and the document title is a menu
  item only. Enter, Tab and Shift+Tab are bound only while a part has hooks.
- **Frozen parts:** `AsciidocEditingParts` (`tableKeys` asked first and `listKeys` second through `EditingKeysHook`,
  `insertTable`, `insertImage`, `insertItems`, `extraMenuItems`, all adding nothing by default) is built by
  `asciidocEditingParts()`, and `AsciidocEditingContribution.contribute` registers the sources: each later package
  (lists and images, tables, completion and diagnostics, word count) adds one line. A key whose hooks all return null
  falls through to the editor.
- **What moved into `markup-editing`** (one step before, Markdown unchanged): `isUrl`; `EditingKeyCombos` (bold, italic,
  strikethrough, code, link, toggle task, `heading(level)`; Markdown's `MarkdownKeys` refers to them and keeps Enter
  and Tab); the toolbar and menu plumbing: `FormatToolbar` with `ToolbarSpec`, `SectionSpec` and `SectionEntry` (the
  four subgroups, the compact Format dropdown, the key labels), `FormatRow`, `editingSubmenu` (the "X (not editable)"
  rule) and `editingMenuItem`. `markup-editing` takes `ikonli-javafx` for them.

## Lists and images
- Lists have no indentation to follow, so the list keys (`AsciidocListKeys`, a pure `EditingKeysHook`) work on the
  marker: Tab adds a character to a `*` or `.` marker (so that a caret at the line start stays), `-` and a number
  become `**` and `..`. Asciidoctor nests by marker, not by length (the engine nests `b` in `1. a` / `. b`), so
  Shift+Tab to level 1 takes the marker of the nearest level-1 item above (a number counted on). An item goes one
  level deeper than the item above it at most (Asciidoctor needs a parent level), to level 5 at most; the subtree is
  the deeper items below it up to the next item that is not deeper. A text line after a blank ends the list (an
  indented one is a literal paragraph of the item), and so does a delimited block unless a `+` line is directly above
  its opening delimiter, which attaches it: delimiter lines are paired (a delimiter closes the open block with the same
  delimiter, else it opens one; a verbatim block takes every line up to its closer) and an attached block is skipped.
  Lines of verbatim blocks are never items (the detection of the inline styles).
- Images use markup-editing's `ImageSupport` and `ImageEditorExtension` (ADR 0211) with `AsciidocLinkSyntax`. The
  forms were measured with the real engine, which decided the details: link and inline image targets are substituted
  like text, so they are percent-encoded except letters, digits, `/`, a `.` before a letter or digit (an encoded
  extension dot turns an xref into an in-page anchor) and a `-` or `_` between two letters or digits (and `./` before a
  leading `%`); labels that hold more than letters, digits, spaces and joined `.`, `-` or `_` are `++` passthroughs,
  except labels with `+` and inline image labels with `"`, which keep the escaped form; the image block does not
  unescape `\]` in its alt text and ignores passthroughs (it writes `&#93;` and `&quot;`, and quotes a text with `,` or
  `=`). The contribution takes the `ProjectDataStore` and `BackgroundTasks` of the window and ends the image threads
  with its handle.

## Tables
Tables are edited as cells, not as text columns: a table is read into its cells in text order (cell per line or row per
line, `cols` or the first line giving the column count, `%header` or the implicit header), and each structural edit
writes the whole table in one normalised form, a `| cell` per line with a blank line between rows, instead of aligning
columns as Markdown does: AsciiDoc cells span lines and carry specs, so alignment would fight the source. The
attribute lines stay and `cols` follows the columns (a table without `cols`, or with one that gives no column, gets
`N*`; `%header` is added when the header was implicit, `%noheader` to a one-column table of several rows without a
header), because the normalised form has no implicit header and no first-line column count.
A table with
cell spans or duplications is read-only for the edits, Tab moves through its cells in text order; a nested `!===` table
is not edited. The table hooks of `AsciidocEditingParts` (`tableKeys`, `insertTable`, `extraMenuItems`) and the format
source (Reformat) are set in `AsciidocEditingContribution`; the Table submenu model is a copy of Markdown's small
`TableMenuEntry` (it moves to `markup-editing` when a third format needs it).

## Completion and checks
Not decided yet.

## Word count
Not decided yet.

## Consequences
- AsciiDoc and Markdown toolbars and menus are built by the same code and differ in specs.
- A mark written next to a word is doubled, which Asciidoctor needs; users see `**` inside words.
- Smart lists, images, tables and link completion are not part of this ADR; their hooks are.
- Added to [../index.md](../index.md).
