# 0216. Cargo view and crate version hints

- Status: accepted; see [0085](0085-gradle-integration.md), [0088](0088-shared-command-runs.md),
  [0089](0089-running-shell-scripts.md), [0053](0053-project-trust.md), [0215](0215-rust-via-rust-analyzer.md),
  [0031](0031-own-tokenizers.md), [0070](0070-window-services.md)
- Date: 2026-12-12

## Context
A `Cargo.toml` opened as plain TOML. Rust users build, test and run their crates from the manifest. The Gradle view
([ADR 0085](0085-gradle-integration.md)) already shows the same idea for build files: the source next to a tree of
what can run, and a run pane ([ADR 0088](0088-shared-command-runs.md)). The `cargo` module already loads a workspace
per Cargo root in the window bean `CargoSession` (`cargo metadata --no-deps`, trust, coverage and toolchain checks).

## Decision
- **The view.** `Cargo.toml`, exactly that name (the only one cargo reads), opens in `CargoFileView` (module `cargo`,
  package `view`): modes **Source | Split | Cargo**, Split by default. The source side is the standard code editor with TOML highlighting.
  `Cargo.lock` and other TOML files stay with the TOML viewer. The Cargo side has a tree of the workspace's
  packages with their targets, a toolbar (Refresh, then Build, Check, Test, Clippy, Doc and Clean), and the shared run
  pane with an arguments field and its history per manifest.
- **The highlighter moves.** The TOML tokenizer moves from toml-editor to editor-core as `CoreHighlighters.toml`, so
  that `cargo` does not depend on a type module of the editors family.
- **Loading.** A view loads when it opens and the session has nothing for its root, again on Refresh, and when the
  folder's trust turns to allow cargo. Views of one root share the session's state, so a second view loads nothing.
  A load that was running when trust came is repeated once if it ended refused. The workspace root is looked up off the
  FX thread (it reads the manifests on the way up), on a thread of its own: the session's thread runs `cargo metadata`
  for up to a minute. A saved Cargo file marks the loaded
  workspace stale ("Manifest changed — Refresh to reload."); nothing reloads by itself.
- **States.** The tree shows a note in its place for each state that is not a loaded workspace: checking the trust,
  not loaded, loading, failed (with cargo's message), no cargo found (with **Install Rust…**, rustup's install command
  in a terminal tab, and **Retry**, which forgets the found toolchain and loads), untrusted (with **Review…**) and
  outside what the trust check covers.
- **Stopping asks.** A run started while another one runs asks first, with Cancel as the default button: stopping kills
  a process (`docs/safety.md`).
- **Runs need no trust**, as a script run ([ADR 0089](0089-running-shell-scripts.md)): a double-click, Enter, a
  context menu entry or a toolbar button is the user's explicit request. They run through `CommandRunner` in the workspace root, in the login
  shell, with every word quoted. The run's process label is "Cargo": the arguments field can hold secrets.
- **Window services.** The view finds its window's parts through the window bean `CargoViews` (the session, the
  trust, the command runs, the cargo setting, Review… and the terminal for Install Rust…), registered by `ide` as a
  window service ([ADR 0070](0070-window-services.md)). `CargoSession` stays free of view concerns.
- **A package double-click** expands or collapses it, as in the Gradle view; it runs nothing. Its actions are in the
  toolbar and its context menu.

## Crate version hints
(The crate version hints get their section in a later package of the Rust round.)

## Consequences
- A Rust project gets Build, Test, Run and friends without a terminal, with the same run pane as Gradle.
- `cargo` now depends on editor-core and command-runs with `api`, and on JavaFX controls.
- The toolbar leaves room for one more button for the version hints.
- A manifest's change is noticed only when it is saved in Thoreau.
