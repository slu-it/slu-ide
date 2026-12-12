# Library code opens read-only

**Modules:** `library-code` (what counts: `LibraryCode`, the setting `LibraryCodeSettings`), `editor-core` (the tab:
`LibraryCodeExtension`, `LibraryLockPolicy` in `dev.sluide.editors.core.library`; the page in
`dev.sluide.editors.core.settings`); decision in [ADR 0150](../adr/0150-library-code-read-only.md)

A dependency you installed is overwritten by the next install, so an edit there is lost (a Cargo crate is extracted
once, so an edit there stays and affects every project using it). Files of library code therefore open locked,
however they are opened (Go to Definition, the explorer, Back and Forward, any open).

## What counts

Decided by the file's path alone (Python, Java classes fetched by a language server, and Rust sources; the rules are a
list, so other ecosystems can be added later):

- inside a virtual environment: an ancestor folder with a `pyvenv.cfg` (`.venv`, `venv`, `.tox/*`, Poetry's);
- under a `site-packages` or `dist-packages` folder;
- under `__pypackages__`;
- the Python standard library (`lib/pythonX.Y`, also outside venvs);
- ty's typeshed stubs;
- Rust sources, matched by folder names under any `CARGO_HOME` or `RUSTUP_HOME` (ADR 0150, amendment 2026-12-12):
  a crate in Cargo's registry (`registry/src/<index host>-<16 hex>/<crate>`, "Cargo crate anyhow-1.0.105"), a git
  dependency (`git/checkouts/<name>-<16 hex>/<rev>`, "Cargo git dependency <name>") and the standard library
  (`rustlib/src/rust/library`, "Rust standard library"). Their banner says why a change is unwise: "`src/lib.rs` is
  library code (Cargo crate anyhow-1.0.105): read-only, as a change affects every project that uses it." (Cargo
  extracts a crate once and never again); for the standard library "… read-only, as builds use the prebuilt library,
  not these sources." (after Edit Anyway: "Editing library code (…): changes affect every project that uses it." and
  "…: builds use the prebuilt library, not these sources."). They lie outside projects, so the explorer shows no icons
  for them.
- Java library classes: a file below `~/.sluide/cache/java-classes` (`LibraryKind.JAVA_CLASS`, described as "Java
  library class"), the documents Go to Definition fetches from a Java language server for the JDK and libraries
  ([code-intelligence.md](code-intelligence.md), ADR 0179). It is checked before the other rules; the banner says
  "`String.java` is a Java library class: read-only, a copy from jdtls that changes don't reach." (the file name
  alone, as the folder is a hash; after Edit Anyway: "Editing a copy of a Java library class: changes don't reach the
  library."). Its changes are not lost on an install, they just never reach the library.

Not library code: a file whose library folder contains the project folder (the venv or the standard library opened as
a project on purpose), and editable installs, which point at project sources.

## The tab

The tab opens read-only (`ExtensibleCodeEditor.readOnlyLock()`, see [file-viewers.md](file-viewers.md)): typing,
paste, Replace, quick fixes and rename edits refuse and Save does nothing; copy, find and navigation work. A banner
says "`json/__init__.py` is library code (Python standard library): read-only, as changes are lost on the next
install." with **Edit Anyway**.

- **Edit Anyway** unlocks this view until it is closed (the views of a split are locked separately). The banner turns
  into "Editing library code (...): changes are lost on the next install." with **Dismiss**. Both buttons give the
  focus back to the text. There is no way to lock the view again. The banner of the Python kinds shows the parent folder
  and the file name (`__init__.py` alone says nothing).
- A moved or renamed file is classified again; a file that stops being library code loses lock and banner.
- A tab with unsaved changes is never locked when the setting is turned on again: it stays unlocked like Edit Anyway,
  so that Save keeps working.
- While locked, the tab shows a lock icon before its name (tooltip "Library code, read-only"), bound to
  `FileView.readOnlyMarked` (`TabLockMarker.kt`, style class `tab-lock`, muted by opacity, so it follows both themes;
  it goes as soon as the flag turns false; [editor-tabs.md](editor-tabs.md)).

## Explorer and closed files

Folders that are library roots in the explorer tree (a folder with `pyvenv.cfg`, `__pypackages__`) get a lock folder
icon and a tooltip ([file-explorer.md](file-explorer.md)). Library files that are not open are never written by rename
or quick fixes, as files outside the project are not ([code-intelligence.md](code-intelligence.md)).

## Setting

Settings → Editor, "Open library code read-only" (`editor.libraryCodeReadOnly`, on by default; applies on OK or
Apply). Off: every open library tab unlocks and loses its banner (also one unlocked with Edit Anyway), and the icons
and the refusal go. On: they lock again, except views unlocked with Edit Anyway or with unsaved changes, which stay
unlocked and show the editing banner (unless it was dismissed before).
While a view is locked, the Convert to UTF-8 button of a Windows-1252 file is disabled (converting would make the view
dirty, which Save then refuses).
