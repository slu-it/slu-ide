# Markdown preview

**Modules:** `markdown-editor` (`modules/editors/markdown-editor`, package `dev.sluide.editors.markdown`) —
`MarkdownFileViewer` (a `PreviewFileViewer`), `MarkdownRenderer`, `MarkdownOutline`, `MdxFileViewer` and the Markdown
and MDX highlighters (`MarkdownLanguages`, `MarkdownHighlighters`);
`editor-preview` — `PreviewFileView`, `TableOfContents`, `PreviewHighlightMirror`; decision in
[ADR 0016](../adr/0016-markdown-preview.md)

- Markdown files (`.md`, `.markdown`) open as highlighted source (left, like every code view) beside a rendered
  preview (right). MDX stays source only: its JSX cannot be rendered.
- A toolbar above switches between **Source**, **Split** (default) and **Preview**. Clicking the selected mode keeps it.
- The preview zooms as a document (controls before the mode buttons, keys, Shortcut+wheel, pinch; no Fit):
  [previews.md](previews.md#zooming-documents).
- Pointing at an image or diagram shows an icon that maximizes it: [maximized-figures.md](maximized-figures.md).
- Rendering: CommonMark with GitHub's tables, strikethrough, task lists, autolinks and heading anchors; fenced code
  with a known language is highlighted like the code views.
- Front matter (YAML between `---` and `---` or `...`, TOML between `+++` lines) at the very start of the file, as in
  SKILL.md, Jekyll or Hugo, shows as a highlighted YAML or TOML code block. It needs a non-blank second line and a
  closing marker. It is not in the table of contents; in the source it is highlighted as YAML or TOML with the marker
  lines as annotations.
- Math, typeset by KaTeX (bundled, works offline): `$…$` inline (no space inside the dollars, no digit after the
  closing one, so `$5 and $6` stays text; `\$` is a dollar sign), `$$…$$` (also within a paragraph) and blocks
  between `$$` lines as display math, and ` ```math ` fences. Like a code fence, a `$$` line without a closing one
  runs to the end of the file.
- Diagrams: ` ```mermaid ` fences are drawn by Mermaid (bundled, works offline, `securityLevel: 'strict'`), in the
  light or dark Mermaid theme, without a code box behind them in either theme; a theme change draws them again.
  Invalid diagrams show Mermaid's error instead. In the source, ` ```mermaid ` and ` ```mmd ` fences are highlighted
  as Mermaid; Mermaid files of their own: [previews.md](previews.md). How fences reach their renderer:
  [Fences](#fences).
- PlantUML: ` ```plantuml ` and ` ```puml ` fences are drawn by the bundled PlantUML in the background ("Drawing the
  diagram…" until then), in both themes' colours; a fence without `@start…` is wrapped in `@startuml`/`@enduml`, and
  errors name the line in the Markdown file. Details, also for the HTML export:
  [plantuml.md](plantuml.md#in-markdown-and-notebooks).
- Images: local ones (relative to the file's folder, or `file:`; png, jpg, gif, svg, webp, bmp, ico up to 10 MB) are
  embedded into the page, since a page loaded from a string may not read files. Larger ones stay as written and do
  not show. The 10 MB are per image: a file with many large images makes a large page, read and encoded on the
  preview's build thread every time it renders. Remote (`https`) images load from the web when the preview renders, as on GitHub.
- Safety: HTML in the file is sanitised (jsoup); scripts, event handlers, styles, frames, forms, inputs other than
  task-list checkboxes, SVG and `javascript:`/`data:` links are removed. Should the preview still end up on another
  page, it stops with a notice and **Show the page again** ([previews.md](previews.md)), and only its own page can
  reach the link bridge.
- Links never navigate the preview. Anchors (`#part`) scroll within it; `http`, `https`, `mailto` and scheme-relative
  (`//host/…`, as `https`) links open in the system browser; relative and `file:` links open the file in a Thoreau tab,
  wherever it is (resolved against the Markdown file's folder, without fragment or query; nothing happens if
  no viewer can show it). The page's script calls one Kotlin bridge
  object (`sluideBridge`), which hands the target to the view's `FileViewHost` ([file-viewers.md](file-viewers.md)).
- The preview follows the light or dark theme of the window.
- Side by side, the preview scrolls with the source: the source line at the top of the source pane is brought to the
  top of the preview (interpolated between the rendered blocks, which carry their source line as `data-line`). Only
  this direction: scrolling the preview does not move the source.
- The source's status line ([status-line.md](status-line.md)) sits below the whole view in every mode; Preview mode
  hides its caret position.
- When the file changes on disk, source and preview update (`FileView.reload`); the preview renders only when the text
  changed, then returns to the source's line (side by side) or to its own scroll position (preview alone).
- Live preview ([live-preview.md](live-preview.md), [ADR 0209](../adr/0209-live-preview.md)): with the switch on the
  preview follows the unsaved text, updated in place (MORPH): the page is built on the preview's build thread and only
  the changed blocks change in the page. A typeset formula or drawn Mermaid diagram whose source stayed is kept (its
  `data-line` moves on), new ones are typeset or drawn; the first formula or diagram of a page, which brings KaTeX or
  Mermaid, loads the page whole. A morph costs about 25 ms + 0.6 ms per 1000 characters (the budget's estimate).
  The double-click, the Read Aloud highlight and Export use the text the page shows.
- The divider keeps its place when switching modes.
- A double-click on text in the preview puts the source's caret at that character, in Split (Preview turns into Split)
  and focuses the source; while the page does not show the editor's text (unsaved changes with live updates off, or
  typing not caught up with), or on something that is no text, at the start of the block's line.
  A double-click on a link does nothing.
  Files dropped over the source in Split are the source's (ADR 0206);
  over the preview side they are refused. Details: [previews.md](previews.md#double-click-to-the-source-previewjumpstosource).
- A click on a task box (`- [ ]`, `- [x]`) in the preview flips it in the source (`[X]` counts as checked), like typing:
  unsaved, one undo step; the mode, focus, caret and scroll stay. Only while the preview shows the editor's text: with
  Live Preview off, after one click the next ones do nothing until the file is saved. Checkboxes written as raw HTML
  do nothing. Details: [previews.md](previews.md#task-boxes-previewtaskbox).
- Table of contents: a toggle at the left of the toolbar (Markdown only) opens an overlay that floats over the top left
  of the source/preview split, in all three modes; it is hidden by default. It lists every heading (also in lists and
  quotes; `#` lines in fenced code or math are none), indented by the rank of its level among the levels the document
  uses (only `##` and `####`: two depths). On opening, the entry of the section with the caret (in Preview mode, with the
  line at the top of the preview) is selected and scrolled into view, and the list has the focus. The entries are always
  current when it opens; while it is open, changes that do not come from the user's own input (e.g. a reload from disk)
  update the entries and the selection (not in Preview mode). Choosing an entry (click, or Enter) puts the
  caret on the heading and brings it to the top of the source; side by side the preview follows by the scroll sync,
  in Preview mode it scrolls to the heading. The overlay closes on choosing, Escape, the toggle and a click elsewhere
  in the view; Escape and the toggle give the focus back to the source (the preview in Preview mode). With live
  updates off the preview shows the saved text, so with unsaved edits above a heading it may land a little off, as the
  scroll sync does; with them on, only until the preview has caught up with the typing.
- Toolbar layout (feature groups, [ADR 0207](../adr/0207-toolbar-groups.md)): the first group is the Soft Wrap
  toggle (hidden in Preview mode; [soft-wrap.md](soft-wrap.md)), the table of contents toggle, the Live Preview
  toggle (hidden in Source mode; [live-preview.md](live-preview.md)) and **Export**, which
  shows in every mode (it exports the text the preview shows offscreen, so it needs no preview). Then the groups that code editor
  extensions add to the source: the Markdown formatting group of [markdown-editing.md](markdown-editing.md) (shown
  while the source shows), then Read Aloud's controls (every mode). On the right: the zoom (hidden in Source) and the
  Source / Split / Preview toggles. In a narrow view the groups compact one by one (the zoom becomes a "100% ▾" menu
  with Zoom In, Zoom Out, Actual size and the levels from 50% to 200%; the mode toggles become one dropdown that shows
  the selected mode); only when all are compact do whole groups wrap, the right side staying at the top right
  ([ADR 0135](../adr/0135-wrapping-toolbars.md)).
- Read Aloud ([read-aloud.md](read-aloud.md#in-the-editor)) highlights the spoken sentence and word in the rendered
  preview as in the source, in the colours of the source, in Split and Preview mode. Side by side the preview follows
  the source by the scroll sync; shown alone it scrolls the word into view when it leaves the view. The page's texts
  carry their source offsets (`<span data-o>`, the page contract of `TextMarks`, [previews.md](previews.md#web-kit-for-other-modules));
  fenced code, math, diagrams, image alt texts and HTML written in the file (whose own `data-o` attributes are
  removed) have none and are not marked, even where they are read aloud. Nothing is marked while the page does not
  show the editor's text (unsaved changes with live updates off, or typing the live preview has not caught up with).
  After the preview renders again or updates in place, the marks come back. The source's
  other overlay layers are not mirrored. Decision: [ADR 0166](../adr/0166-read-aloud-highlight-in-markdown-preview.md).
- Export: the toolbar's export menu (in the first group, every mode) writes the document as a self-contained
  HTML file beside it: [markdown-export.md](markdown-export.md).
- Known gaps: the diff of a modified file ([git-diff.md](git-diff.md)) has no preview, it is highlighted as Markdown.
  Scroll sync goes from source to preview only.

Markdown content that is not on disk (`ContentFileViewer`, e.g. a decrypted file) is shown by the same preview; its path is virtual and never read. Export is not created for confidential content.

## Fences
- `MarkdownRenderer` and the notebooks' Markdown cells and Markdown outputs know no diagram language: a fence whose
  language (`fenceLanguage`) a `FenceRenderer` bean draws goes to that renderer (`FenceRenderers` looks it up, a
  language two renderers claim fails at start), all others are highlighted through the `SyntaxHighlighters` lookup,
  plain code without a highlighter. The renderers today, in their `@Order`: `PlantUmlFenceRenderer` (`plantuml`,
  `puml`; a blank fence stays code), then `MermaidFenceRenderer` (`mermaid`); sessions insert and draw in that order,
  so an HTML export lists PlantUML's problems before Mermaid's (math's come last). ` ```markdown ` fences stay source.
  Since the fences' sessions decide what a page loads, a `<pre class="mermaid">` written as HTML in the file is not
  drawn (before 2026-12-01 it was, as Mermaid loaded for any `pre.mermaid` on the page).
- Each Markdown and notebook view gets one `FenceSession` per renderer (`FenceSessions`) with its preview, which
  renders the view again when a drawing it asked for arrives; the sessions are closed when the view is disposed. Their
  page state is touched only by the page builds on the preview's build thread; PlantUML's `DiagramRenders`, which
  the builds ask while drawings arrive on the FX thread, guards its own (ADR 0209). A
  session writes a placeholder per fence (`FenceBlock`: language, code, the fence's `data-line`, the first content
  line, the label of error lines: "Cell N, line" in a notebook's Markdown cell, "Cell N output, line" in a Markdown
  output, whose lines are the output's), which passes the sanitiser; after sanitising, the
  preview calls `insert`, the HTML export `drawAll` (both themes, waiting for every drawing). The placeholders carry
  no text runs (`data-o`), so Read Aloud and text marks skip them. A session names its page assets (`PageAsset`):
  Mermaid's stylesheet, library and script, PlantUML's stylesheet. A page loads those of the sessions that wrote a
  placeholder for it, KaTeX (`MathAssets`) only if it has math; the HTML export takes their stylesheets only. The
  frame and the owners of the assets: [previews.md](previews.md#page-frame-and-page-assets).
- Notebooks reach this rendering through `MarkdownRendering` (`CommonMarkRendering`, one `MarkdownSession` per view),
  not through `MarkdownRenderer`; without that bean their Markdown shows as text.
