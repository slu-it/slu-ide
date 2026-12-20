# Cargo

`Cargo.toml` opens in the Cargo view: the manifest beside the workspace's packages and targets and a terminal that
runs them. Decisions: [ADR 0216](../adr/0216-cargo-view-and-crate-version-hints.md); the run pane:
[ADR 0088](../adr/0088-shared-command-runs.md); the Rust language support: [rust.md](rust.md).

## The view
- Modes **Source | Split | Cargo**, top right; **Split** is the default: the source on the left, on the right the
  package tree above the run pane. Only `Cargo.toml`, exactly that name (the only one cargo reads), gets the view;
  `cargo.toml`, `Cargo.lock` and other TOML files stay plain TOML source.
- The source side is the normal code editor with TOML highlighting.
- The toolbar: [Soft Wrap](soft-wrap.md), **Refresh**, then **Build**, **Check**, **Test**, **Clippy**, **Doc** and
  **Clean**. Refresh and the actions hide while only the source shows. The actions act on the selected package, or the
  package of the selected target, else the package of the opened manifest; they are greyed out when there is none (a
  virtual workspace's root manifest with nothing selected). The buttons take no keyboard focus.

## Loading the packages
- The packages come from `cargo metadata --no-deps` in the workspace root (the workspace above the manifest whose
  members include it, else the manifest's own folder). They load when the view opens and nothing of that root is
  loaded yet, on **Refresh**, and when the folder becomes trusted. Every view of one workspace in the window shows the
  same list; a second view loads nothing.
- The tree says, in place of the packages:
  - "Checking project trust…" while the folder's trust is checked;
  - "Cargo is off until the folder is trusted." with **Review…** (the trust dialog);
  - "Loading…" while the workspace root is looked up (off the FX thread: it reads the manifests on the way up) and
    while cargo runs;
  - "Could not load the packages — Refresh to try again.", with cargo's output below it (up to its last 20 lines,
    warnings included, monospaced in a box that scrolls and can be selected), or Thoreau's own sentence when cargo did
    not start or its output was unusable ("cargo did not start: …", "cargo metadata took longer than 60 s");
  - "No cargo found." with **Install Rust…** (rustup's install command in a terminal tab named "Install Rust", reused
    by the next click: an ended tab is replaced, a running one asks "Install Rust is still running. Stop it and run
    again?" first) and
    **Retry** (looks for cargo again and loads; a Retry of the Rust notice or a new cargo path loads it as well, without a
    click);
  - "This Cargo project is outside what the trust check covers." for a manifest outside the project folder, in a
    hidden folder, `target`, `node_modules`, `build`, `out`, below a symbolic link or more than 8 folders deep (as
    for rust-analyzer, [rust.md](rust.md));
  - "The packages are not loaded — Refresh to load them." when nothing was loaded.
- After a Cargo file of a loaded workspace is saved, the tree stays and a note above it says "Manifest changed —
  Refresh to reload." Nothing reloads by itself.
- Cargo is a tool of the project trust prompt ([project-trust.md](project-trust.md)); `cargo metadata` follows the
  folder's `.cargo/config.toml`, so loading waits for the trust. Runs do not: each is the user's own click.

## The package tree
- One row per package, `name version`. With one package it is expanded; otherwise only the package of the opened
  manifest is.
- Below a package its targets, in the order lib, bin, example, test, bench, each with its kind dimmed before the name;
  a target that needs features shows them dimmed after it, e.g. `demo  (features: extra)`. Build scripts are not
  listed.
- **Double-click** or **Enter** on a target runs it: a bin or example `cargo run`, a test `cargo test --test`, a bench
  `cargo bench --bench`, a lib its unit tests (`cargo test --lib`), with the target's required features. On a package
  a double-click expands or collapses it, as in the Gradle view.
- The **context menu** of a target has its own run (Run, Test or Bench), then the package's actions; a package's has
  its actions (Build, Check, Test, Clippy, Doc, Clean).

## Runs
- Runs show in the run pane's terminal, in the workspace root, with the cargo of the Rust settings (`rust.cargo.path`)
  when that is an absolute path to an executable file, else `cargo` from the login shell; every word is quoted for the shell.
- The **arguments** field adds its words after cargo's own (`--release`, `-- --help` for the program); quotes group
  words, an unclosed quote shows in the status and runs nothing. The last 20 arguments of runs are kept per manifest
  (Down opens them).
- **Stop** and **Rerun** are in the run pane; Rerun repeats the last run with the current arguments. Starting a run
  while another one is going asks to stop it first, with Cancel as the default button (Enter keeps the running one);
  closing the window while a run is going warns, as for Gradle.
- The background tasks list a run as "Cargo: <command>"; the process list shows "Cargo" only, since the arguments may
  hold secrets.

## Crate version hints
**Check Crate Versions** (the Cargo view's toolbar, or Code → Check Crate Versions while a `Cargo.toml` editor has the
focus) looks up the crates of the manifest's text, unsaved edits included, on crates.io's index. Opening a manifest
fetches nothing. A background row "Checking crate versions" shows the progress and has a cancel; both entries are
disabled while a check runs.

- A dependency whose requirement misses the newest version gets a blue mark on the requirement; hover shows "Newer
  version 2.1.0 available (1.0.215 is the newest that matches "1.0")". Alt+Enter offers "Update to 2.1.0", which
  rewrites the requirement and keeps its operator and its number of parts (`1.0` becomes `2.1`, `^1` becomes `^2`).
  Yanked versions and, unless the requirement names one, pre-releases do not count.
- Entries with `path`, `git`, `registry` or `workspace = true`, and crates the index does not know, get no mark;
  `package = "..."` names the crate.
- The answers are kept until the window closes and replaced by the next click, so the marks follow your edits. Every
  open `Cargo.toml` of the window is analysed again at once. Each window keeps its own answers: another window
  shows no marks until you check there.
- When no crate could be reached (offline), the row ends as failed and an alert shows "Could not reach
  index.crates.io."; when only some failed, or when you cancel, nothing is said and those crates get no mark.
- Limits: 200 crates per click, 10 s and 5 MiB per crate. Nothing runs from the project, so no trust is needed.

## Limits
- Runs use the cargo of `rust.cargo.path` if it is usable (else the setting is ignored, as in the lookup), else
  `cargo` of the login shell's `PATH`, while loading the packages also
  finds cargo in `$CARGO_HOME/bin`, `~/.cargo/bin` and Homebrew. Where only those find it, the tree loads but runs say
  "command not found": set `rust.cargo.path` then.
- Changes to a manifest made outside Thoreau are noticed on Refresh only.
- Saving a Cargo manifest, config or `rust-toolchain` file in Thoreau marks the packages stale; the next load of any
  root after it, whatever its state, asks the trust check again, so a changed config (a `rustc` wrapper) is a question
  first. A change from outside (a
  pull) asks only when the window opens.
- Crate versions are checked only on the click, per window; answers from earlier clicks stay until the next one.
