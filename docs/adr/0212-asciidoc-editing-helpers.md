# 0212. AsciiDoc editing helpers

- Status: accepted; amends [0211](0211-shared-markup-editing-library.md); follows [0206](0206-markdown-editing-helpers.md); amended by [0213](0213-status-line-of-text-editors.md) (the count shows in the status line's words metric)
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
- `AsciidocLinkCompletionSource` (trigger characters `:`, `/`, `#`, `<`) and `AsciidocDiagnostics` (source name
  "AsciiDoc") are registered by `AsciidocEditingContribution`, which gets the `AsciidocConversions` engine as its
  constructor parameter. Both run off the FX thread (the completion on a virtual thread `asciidoc-link-completion`)
  and wait for the engine with `awaitReady`. The backend never cancels a completion's future: after 2 s
  (`SOURCE_TIMEOUT`) it only drops it. So the completion ends its own wait for a cold engine 2 s after the request
  (`engineWait`) or when the future is cancelled, and no thread waits on for ever. An engine that fails to start gives
  no items and no diagnostics.
- The context of a completion is found by a rule over the caret's line (`asciidocLinkContext`), not by parsing the
  half-typed text: a macro (also behind a word character: Asciidoctor reads `xlink:` as a link) opens a target up to
  `[`. Not completed: on comment lines (`//` not followed by `/`), in delimited verbatim blocks, in indented literal
  paragraphs (after a blank line) and inside `pass:[...]` or a constrained `+...+`. That scan (`opaqueLines`, and a
  regular expression for the passthrough) is a heuristic; the checks do not use it.
- Paths are listed by markup-editing's `listFolder`; an image's folder comes from the conversion's `imagesdir`
  (ADR 0210) and is listed only when its normalized path lies inside the root lexically (a document must not make
  completion open `//host/share`; a path the user types is listed as typed); an include lists only folders whose real path is inside the root. Anchors are the catalog of a
  conversion of the text (or of the other file): explicit ids and the ones Asciidoctor gives sections.
- **Writing a target.** The inserted text must read back as the name. Asciidoctor changes `--`, `__`, `...`, `'` and
  more in a macro target, and cuts it at `#`, `?` and `{`. So every character is percent-encoded, as UTF-8, except
  letters and digits (`Character.isLetterOrDigit`), `/`, a `.` followed by a letter or digit, and a `-` or `_`
  between two letters or digits; a result that starts with `%` gets `./` before it (only where the target starts: `sub/%2Dx.adoc` after a typed folder).
  `notes (1).adoc` is `notes%20%281%29.adoc` (a dot in front of the extension stays, or the xref would render as an
  in-page anchor), `-x.adoc` is `./%2Dx.adoc`. When the typed part of the name holds an escape, the labels are given in
  that written form, so that the popup's prefix filter works. The checks read the written form the same way (they cut
  at `#` and `?`, then decode).
- The root is the preview's (`Preview.root`: the project folder when the file lies in it, else the file's folder);
  `previewRoot` repeats that rule (a test compares the two; for the file system root, which has no folder, it
  answers with the file itself where `Preview.root` has no answer).
- **The checks take their targets from the rendered page.** The conversion is made anyway; `a[href]` and `img[src]`
  of its body, each on the `data-line` of its block (a table cell: the nearest line above), say which written macros
  Asciidoctor really renders as links and images: a macro in a listing, an indented literal paragraph, `+...+` or
  `pass:[...]` is text and not checked, `xlink:` and `ximage:` are. A written macro is matched to a rendered value on
  the lines up to the next block. Asciidoctor's own rule for an xref decides what is a file (`substitutors.rb`): with
  a `#` after the first character the path is that file, `.adoc` added when it has no extension (`xref:other#a` is
  `other.adoc#a`); without `#` it is a file only with an extension, else an id, which Asciidoctor reports itself. What
  stays a heuristic: a macro that is text and an identical one that is a link in the same paragraph are both checked,
  and a target Asciidoctor changes on rendering (`it's`) is not matched and so not checked.
- The checks map every `AsciidocProblem` to its whole line (code `asciidoctor`) and add `broken-link` and
  `broken-anchor` warnings for local targets and `xref:file#id`. Internal references and missing includes are not
  added to. Another file is only read when it is a regular UTF-8 file of up to 1 MiB whose real path is inside the
  root (`readSmallText`, `docs/safety.md`). A target is looked up only when its normalized path lies inside the root,
  as for the export's stylesheet: an absolute or outside path would make the file system contact a host (`/net/...`,
  `//host/share`) from an untrusted document, so it is left unchecked.

## Word count
`AsciidocWordCounter` (a `WordCounter` of `editor-core`, amended by 0213; registered with a `WordCountExtension` for AsciiDoc sources)
counts by an exact line scan over the highlighter's line rules (`AsciidocLines`), not by a regex over the text and not
through Asciidoctor: the conversion is slow and asynchronous, the count must follow every edit. What is kept goes into
one flow that `WordRules.count` counts; inline marks are deleted so that a marked word stays one, every other skipped
construct leaves a space. The scan is linear: each line is read a bounded number of times, a block searches its closing
line once and an unclosed one runs to the end of the text, and the inline scans stop at the characters a name cannot
contain. A selection is a fragment of its own, as in Markdown (ADR 0206). The inline scan is `AsciidocInlineWords`. A
mark goes only where `AsciidocInlines` pairs it, as Asciidoctor does: the highlighter reports each pair it closes
(`onPair`), every mark goes into the flow, and the counter takes out the paired ones once the last line is read, since
a mark may pair with one lines later. A mark that pairs with none, doubled or single, stays as text and ends the word
(`a__b`, `a**b`, `3*.5` and `snake_case` are two, two, two and three words); `^x^` and `~x~` pair when no blank lies
between them. The marks of a paragraph pair across its lines, and a blank line or a block ends the pairing; so do the
text pieces Asciidoctor substitutes each on its own: a list item (with its continuation lines; a callout `<1>` starts
one too, a marker inside another paragraph is text, and the lines of a block in a list item are no item's), a
description list term, a table cell, a section or block title, an image's alt text. A role (`[.role]`, `[#id]`) goes
with the mark right after it when that pairs, and is text otherwise. The author and revision lines under a level-0 title
(the first block) are skipped, as Asciidoctor's `parse_header_metadata` reads them; attribute entries follow
Asciidoctor's name rule (anything but a colon after a word character); a cell spec is Asciidoctor's `CellSpecStartRx`
and `CellSpecEndRx` as a scan. The limits are in the feature page.

## Consequences
- AsciiDoc and Markdown toolbars and menus are built by the same code and differ in specs.
- A mark written next to a word is doubled, which Asciidoctor needs; users see `**` inside words.
- Smart lists, images, tables, link completion and the word count are later packages of the same round; each adds its hook to the extension's parts (see above) and has its section here.
- Added to [../index.md](../index.md).
