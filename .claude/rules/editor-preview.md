---
paths:
  - "modules/editors/editor-preview/src/main/**/*.kt"
---

# The `editor-preview` module

- A new Spring bean in `dev.sluide.editors.preview` is also found by the ide's viewer scan
  (`ide/src/test/.../editors/AllViewers.kt`), which has no beans from other modules: run the `:ide` unit tests
  (`AllViewersTest`) too, and exclude the bean there if it needs one.
- editor-preview knows no type module and no type's viewer (ADR 0203): it never imports `dev.sluide.previews` or the
  module of a file type; types plug in through `Preview`, `FenceRenderer`, `MarkdownRendering` and `PageAsset`. What
  the type modules need of it is public; what only the base uses stays `internal`.
- Resource paths are absolute and unique per module (`/dev/sluide/editors/preview/...`); `text-marks.js` stays beside
  `TextMarks`. The page frame order (base CSS, owner CSS, `preview.js`, `TextMarks.SCRIPT`, owner scripts, init calls)
  is load-bearing (ADR 0203, "Interactions").
