---
paths:
  - "modules/previews/src/main/**/*.kt"
---

# The `previews` module

- A new Spring bean in `dev.sluide.previews` is also found by the ide's viewer scan
  (`ide/src/test/.../editors/AllViewers.kt`), which has no beans from other modules: run the `:ide` unit tests
  (`AllViewersTest`) too, and exclude the bean there if it needs one.
