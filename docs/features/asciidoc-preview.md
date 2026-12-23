# AsciiDoc preview

**Modules:** `asciidoc-editor` (`modules/editors/asciidoc-editor`, package `dev.sluide.editors.asciidoc`) —
`AsciidocFileViewer` (a `PreviewFileViewer`), the preview in `preview` (`AsciidocPreview`, `AsciidocPage`,
`IncludeWatch`, `AsciidocOutline`, the export `AsciidocHtmlExport`, see [asciidoc-export.md](asciidoc-export.md)), the engine in `engine` ([ADR 0210](../adr/0210-asciidoc-engine.md));
`editor-preview` — `PreviewFileView`, `TableOfContents`

- AsciiDoc files (`.adoc`, `.asciidoc`, any case; `.asc` stays a PGP key) open as highlighted source beside a preview
  rendered by Asciidoctor, like Markdown ([markdown-preview.md](markdown-preview.md)): **Source**, **Split** (default)
  and **Preview**, the document zoom, the divider and the reload behave the same. An encrypted scratch file
  (`x.adoc.sluenc`) opens the same way.
- What is shown: the document as Asciidoctor converts it (embedded, with the title as `<h1>`; ADR 0210 has the
  options), in Asciidoctor's default look: its stylesheet from the gem, after the previews' base stylesheet, and
  between them `asciidoc-preview.css`, which takes back the base rules Asciidoctor's stylesheet leaves alone (heading
  rules, table borders, listing backgrounds), so that headings, admonitions (with text labels: SECURE allows no font
  icons), tables and listings look as in Asciidoctor's own HTML. The document sits in `#content`, as in Asciidoctor's
  page. The fonts are the local fallbacks of that stylesheet (Asciidoctor loads its web fonts from Google; the preview
  loads nothing remote). A `:toc:` in the document is rendered in the page as Asciidoctor does.
  The preview ignores the document's `:stylesheet:` and `name.css`, which the HTML export inlines.
- Pointing at an image or diagram shows an icon that maximizes it: [maximized-figures.md](maximized-figures.md).
- **Always light**, also in the dark theme (the user's decision): the page's body has the class `always-light`, for
  which `sluide.setDark` keeps it light ([ADR 0203](../adr/0203-editor-modules-per-file-type.md), amendment
  2026-12-10).
- `[source,x]` listings are highlighted like the code views when `x` is a known language; a listing with callouts
  (`<1>`) stays as Asciidoctor wrote it, unhighlighted.
- Diagrams: `[plantuml]`, `[puml]` and `[mermaid]` blocks (and `[source,…]` with one of those languages) are drawn by
  the same fence renderers as Markdown's fences ([markdown-preview.md](markdown-preview.md#fences)); a diagram tool's
  error names the line of the AsciiDoc file.
- Safety: passthrough blocks bring the author's HTML; the page is sanitised as Markdown's is. Images: local ones of the
  types Markdown knows (png, jpg, gif, svg, webp, bmp, ico) up to 10 MiB are embedded into the page, as in Markdown
  ([markdown-preview.md](markdown-preview.md)), also when they lie outside the project or behind a link; every other
  image (remote, larger, of another type, missing) loses its picture and shows its alt text. The page loads nothing
  remote: the stylesheet's imports and remote `url()`s are dropped too.
- Links: cross references to another document (`xref:other.adoc#id[]`, written as `other.adoc#id`) open that file in a
  tab; `<<id>>` and other `#id` links scroll within the page; web links open in the browser
  ([markdown-preview.md](markdown-preview.md) has the rules).
- Live preview ([live-preview.md](live-preview.md)): updated in place (MORPH) while typing; the budget's estimate is
  10 ms + 0.57 ms per 1000 characters (the spike's measure). Scroll sync from source to preview as in Markdown, by the
  `data-line` of the blocks.
- Checklist items (`* [ ] a`, `- [x] a`, `* [*] a`, nested too) show disabled checkboxes instead of Asciidoctor's
  ✓/❏ glyphs; clicking one flips the box on the item's line in the source, like typing: unsaved, one undo step; mode,
  focus, caret and scroll stay; only while the preview shows the editor's text (with Live Preview off, after one click
  the next do nothing until saved). A box shows only on an item whose own line has one (`[ ]`, `[x]` or `[*]` and a
  space): items that come from an `include::` and bullets we do not read as lists (`•`, six stars) keep Asciidoctor's
  glyphs (in an `%interactive` list a disabled box that does nothing) and do nothing, as does anything that is no
  checklist item. The HTML export keeps Asciidoctor's ✓/❏. See [previews.md](previews.md) "Task boxes".
- A double-click in the preview goes to the start of its block's line in the source: the page has no source offsets
  of its text, so no character jump and no Read Aloud highlight in the page.
- Table of contents: the same overlay as Markdown's. It lists the section titles as Asciidoctor 2.0 reads them:
  - one-line titles (`=` to `======`, the document title as level 1, and Markdown-style `#` titles) and underlined
    (two-line) titles: a line of text underlined with `=`, `-`, `~`, `^` or `+` (levels 1 to 5) whose length is at most
    one character off the text's; a text line that starts with `.` or has no letter or digit is underlined by nothing;
  - a title starts a block: a title line right after a paragraph line is more of the paragraph. Block metadata (an
    anchor `[[id]]`, a block title `.Title`, an attribute entry `:name: value`, a block attribute line) leaves the
    start of a block open, so a title after it counts; preprocessor directives (`ifdef::`, `ifndef::`, `ifeval::`,
    `endif::`) are skipped as Asciidoctor's preprocessor removes them (the content between them is read either way);
    a one-line conditional (`ifdef::x[Some text]`) is skipped whole, since the scanner cannot know the attribute;
  - the text is plain: bold, italic, monospace and highlight marks go when they pair up as Asciidoctor's do (doubled
    anywhere, single ones at word boundaries, so `C#` and `snake_case` keep theirs); a closing run of the title's own
    markers after a blank goes (`== x=` keeps its `=`); attribute references stay as written;
  - `[discrete]` headings are listed; `//` comment lines are none;
  - titles inside delimited blocks are none. As in Asciidoctor, a block runs to the first line equal to its opening
    delimiter (same kind and length), also when that line sits in a block inside it: blocks do not nest for the
    scanner. A fence ends only at a bare fence; an unclosed block runs to the end.

  A scanner on the FX thread reads the text, not the engine.
- "Starting Asciidoctor…": the engine starts when the first AsciiDoc view opens (1 to 2 s); until it is ready the
  page says so and then renders. A failed start says "Asciidoctor could not start: …".
- Includes: `include::` reads files inside the project (or the file's folder outside a project; ADR 0210). The
  preview watches the folders of the files the last render included (also missing ones it named) and renders again
  when one of them is saved, created or deleted, keeping the source's line side by side as on a reload. A missing
  folder on the way is waited for in the nearest folder above it that exists, up to the root, and a folder deleted and
  created again is watched again, also when both happen at once (a branch switch). The folders are looked up on disk
  on the build thread, not the FX thread.
- STEM: formulas (`:stem:`, `stem:[…]`, `latexmath:[…]`, `asciimath:[…]`, `[stem]`, `[latexmath]` and `[asciimath]`
  blocks) are shown as their source text; a banner above the page says so ("STEM formulas are shown as source
  text").
- Known limits:
  - the double-click jumps by block only (see above);
  - unsaved edits of an included file in another tab are not shown, only what is saved;
  - a diagram block's title and id are lost (ADR 0210);
  - the table of contents reads only the file's own text: section titles of included files are not listed, and titles
    inside an `ifdef::`/`ifndef::` block are listed whether or not the attribute is set (the page's own `:toc:` shows
    what Asciidoctor rendered);
  - the HTML export has its own limits ([asciidoc-export.md](asciidoc-export.md)).
