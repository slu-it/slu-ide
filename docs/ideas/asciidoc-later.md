# AsciiDoc: ideas left for later

ADR 0210 to 0212 added AsciiDoc: the engine, the preview and the export
([asciidoc-preview.md](../features/asciidoc-preview.md), [asciidoc-export.md](../features/asciidoc-export.md)) and the
editing helpers ([asciidoc-editing.md](../features/asciidoc-editing.md)). Left out when the round was planned:
- **Read Aloud:** in the source and the preview. The page carries no inline source offsets (`data-o`), only block
  lines, so the spoken word cannot be marked in the source the way Markdown does.
- **PDF export:** asciidoctorj-pdf (another JRuby gem, several MB), or a print-to-PDF of the page shared with Markdown.
- **STEM:** `stem:[…]` and `[stem]` blocks through the bundled KaTeX; today they show as source text.
- **Dark preview:** the page is always light, with Asciidoctor's default stylesheet; a dark variant needs a stylesheet
  of our own.
- **Attribute completion:** `{name}` from the document's attribute entries and Asciidoctor's built-in attributes.
- **Go to the target:** Go to Definition on an `include::`, `xref:` or `<<id>>` target.
- **Live text of included files:** an included file open with unsaved edits in another tab shows its saved text.
- **`.asc` by content:** `.asc` stays PGP armor; a file with AsciiDoc content could open as AsciiDoc.
- **AsciidoctorJ 4.0:** the pure-Java port without JRuby (a smaller jar, a faster start, no `Unsafe` warning), once
  released. The engine is coded against `asciidoctorj-api` for that switch.

Found while building it:
- **Translate:** a nested macro can leave a stray `]` in the sent text; curved quotes (`` "`a`" ``) are kept as code;
  Markdown-style `##` headings, index terms (`((term))`), bibliography anchors (`[[[ref]]]`) and a `term::` whose
  description follows after a blank line, indented, are translated as text; `{a}[[id]]` and a `note:…[]` macro are
  kept whole; a table line starting with `.NET` is read as a block title.
- **Export stylesheets:** remote references in an inlined stylesheet are removed on a best-effort basis
  (`withoutRemote`), so an obfuscated one can still load in a browser (the export page's known limits); a CSS
  tokenizer, or a content security policy in the exported page, would close it.
- **Link checks by rendered line:** a written link is checked when a rendered link of the same target lies in its
  block's line range, so a link in a block title, a target Asciidoctor rewrites (`it's`, `.asciidoc#x` to `.adoc#x`)
  or a normalised image path (`sub/../pic.png` under `imagesdir`) goes unchecked; source columns in the page would
  make it exact.
- **Undecodable preview images:** WebKit decodes an image it does not know through JavaFX's `ImageIO` fallback on the
  FX thread, which loads AWT there (Markdown's preview too).
