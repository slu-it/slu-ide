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
  A load that was running when trust came is repeated once if it ended refused. The session itself follows the project
  trust: when the trust changes to allow cargo, the roots it holds as untrusted go back to not loaded, so that every
  reader (a view that opens later, Run Tests) loads them again, as a forget of the lookup resets the roots without
  cargo. The workspace root is looked up off the
  FX thread (it reads the manifests on the way up), on a thread of its own: the session's thread runs `cargo metadata`
  for up to a minute. A saved Cargo file marks the loaded
  workspace stale ("Manifest changed — Refresh to reload."); nothing reloads by itself. `rust-toolchain(.toml)` counts
  as a Cargo file, and a `.cargo/config(.toml)` or `rust-toolchain(.toml)` in a folder above a root, inside the project
  folder, marks it too. Any such file saved inside the window's folder sets a session-wide flag, whatever the roots'
  states: the next load of any root runs `ProjectTrust.recheck` instead of `allows`, on the session's thread, and the
  flag is spent by that recheck, whatever it answers; a file saved while the recheck runs asks once more before the
  load goes on. A refusal ends the load untrusted (the trust state becomes Ask)
  and cargo does not run. A forget of the cargo lookup while a load looks for cargo makes it look again. A change made outside Thoreau still
  asks only when the window opens.
- **Runs use the cargo path only when usable** (`usableCargo` of `rust-common`: absolute, a regular executable file), as
  the lookup does; otherwise they run plain `cargo`.
- **States.** The tree shows a note in its place for each state that is not a loaded workspace: checking the trust,
  not loaded, loading, failed (with cargo's message), no cargo found (with **Install Rust…**, rustup's install command
  in a terminal tab, and **Retry**, which forgets the found toolchain; every forget, also from the Rust notice or a new cargo path, resets the
  roots without cargo and the views load them again), untrusted (with **Review…**) and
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
- **Triggers.** Opening a `Cargo.toml` fetches nothing. The user clicks **Check Crate Versions**, in the Cargo view's
  toolbar or in the Code menu (enabled while the focused editor's file is named exactly `Cargo.toml`, no accelerator).
  Both are disabled while a check runs; one check runs per window. `CrateVersionChecks` is a window bean.
- **The fetch.** The crates of the manifest's current editor text, unsaved edits included, are asked of the crates.io
  sparse index (`https://index.crates.io/<prefix>/<name>`) through `CratesIndex` on a virtual thread: 10 s per request,
  5 MiB per answer, at most 200 crates, 8 requests at a time, a generic User-Agent. A Background Tasks row "Checking
  crate versions" has a cancel; a cancelled check keeps the earlier answers. No project code runs, so no trust check:
  the fetch is the user's click, like Update Downloaded Schemas (ADR 0200).
- **The cache.** The answers (found or unknown crates; failed ones are not kept) live per window in a
  `CrateVersionCache`, replace the earlier answers of the same crates on the next click, and are cleared when the
  window closes (closing also cancels a running check, which ends its row as cancelled, and a closed window's cache is
  never filled). Closing the Cargo view does not cancel a check. After the answers are in, every open `Cargo.toml` of
  the window (and the file the check started from) is analysed again through `CodeIntelligence.refreshSources`, as
  `JsonYamlContribution` does after a schema download: workspace members and a manifest renamed during the fetch show
  their marks at once. Each window keeps its own answers: a manifest open in another window gets no marks until a
  check runs there.
- **The marks.** `CrateHintsSource`, a `DiagnosticsSource` named `crates.io` for files named exactly `Cargo.toml`
  (ADR 0196), reads only the cache, never fetches. Each dependency whose crate has cached versions and whose
  requirement misses the newest one gets an INFORMATION mark on the requirement text (between the quotes) with
  `VersionHints`' message. The cache is per crate name, so the marks follow later edits of the text. Crates the index
  does not know and failed ones get nothing.
- **The fix.** Alt+Enter offers "Update to <newest>", an edit of the requirement text only (the quotes stay) that
  keeps its operator and number of parts (`0.4` becomes `1.0`, `^1` becomes `^2`); a requirement that cannot keep its
  form (`<0.5`) gets the mark without a fix.
- **Errors.** When no crate was answered (all failed, e.g. offline), the task ends as failed and an alert in the
  window shows the host only ("Could not reach index.crates.io."); the alert is a seam of `CrateVersionChecks`, as
  `SchemaUpdates.showResult` is. A partial failure and a cancel show nothing. A throw in the background work ends the
  task and frees the window all the same.
- **Module.** `cargo` depends on `editor-intelligence` (`api`), as http-client does: `CrateHintsContribution` is a
  window `IntelligenceContribution` that registers the source and the refresh and takes both away with its handle.

## Consequences
- A Rust project gets Build, Test, Run and friends without a terminal, with the same run pane as Gradle.
- `cargo` now depends on editor-core and command-runs with `api`, and on JavaFX controls.
- Crate versions are looked up only on the user's click; a stale answer stays until the next click.
- A manifest's change is noticed only when it is saved in Thoreau.
