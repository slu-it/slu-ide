# One module for writing a file atomically

Not decided. [ADR 0203](../adr/0203-editor-modules-per-file-type.md) ("Module API" and "Outcome") left it as a follow-up:
modules may not depend on `ide`, and copying a small helper into each module was cheaper than a module for it.

## What exists
Writing a temp file next to the target and moving it with `ATOMIC_MOVE` (keeping the permissions, cleaning the temp
file up on failure) is written out again and again. `writeAtomically` itself has copies in `ide`
(`conversions/AtomicWrite.kt`), `local-models` (`AtomicWrite.kt`), `diagnostics` (`CaptureFolders.kt`),
`editor-intelligence` (`edits/ClosedFiles.kt`) and `json-yaml-editor` (`schema/AtomicWrite.kt`), all `internal`; the
ADR counted `encrypted-files` and `barcodes` as copies too (`AtomicFileWrite.kt`, `ui/WriteReplacing.kt`), and
`editor-preview`'s `writeReplacing` (`FileExport.kt`) is a variant with the replace question in front. Others do the
same inline (`project-data`, `settings`, `git`, `json-schema`, `java-editor`, `jshell`). The copies differ in small
ways (permissions, the temp file's name, whether the parent folder is created), which a shared version has to settle.

## The idea
A small foundation library without Spring beans (`file-writing`, say), next to `child-processes` and `file-watcher`:
`writeAtomically(target, bytes | text | writer)` with one decision for each difference above, and `writeReplacing` on
top if the dialogs agree. Every module that has a copy then depends on it; the copies and their duplicated tests go.

## Open
- Which of the differences are intended (for example `encrypted-files` keeps owner-only permissions) and which only
  grew apart.
- Whether `settings` or `project-data`, which most modules already depend on, should hold it instead of a new module
  (a new module is the rule of ADR 0047 for something two modules need; here it is a dozen).
- The tests: one set in the new module instead of one per copy, and the failure case (a move that fails leaves no
  temp file) has to be tested once for real.
