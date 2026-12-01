---
paths:
  - "modules/editors/editor-core/src/main/**/*.kt"
---

# The `editor-core` module

- A new Spring bean in `dev.sluide.editors.core` is also found by the ide's viewer scan
  (`ide/src/test/.../editors/AllViewers.kt`), which has no beans from other modules: run the `:ide` unit tests (`AllViewersTest`) too, and exclude the bean there
  if it needs one.
- editor-core knows no language viewer and no custom highlighter (ADR 0203): it never imports `dev.sluide.editors.simple`
  or the module of a file type. What the language viewers and other modules need of it is public; what only the core
  uses stays `internal`.
