# 0215. Rust through rust-analyzer: a pinned download, the user's cargo, folders mode, trust before the start

- Status: accepted; see [0142](0142-language-server-foundation.md), [0151](0151-workspace-folders-per-project.md),
  [0160](0160-document-gate-and-kept-diagnostics.md), [0179](0179-java-via-jdtls.md),
  [0148](0148-diagnostics-quick-fixes-semantic-highlighting.md), [0150](0150-library-code-read-only.md),
  [0053](0053-project-trust.md), [0159](0159-shared-server-tool-layer.md), [0143](0143-tool-installs.md)
- Date: 2026-12-12

## Context
The Rust round adds Rust as the fourth language on the language-server foundation. A spike with rust-analyzer
0.3.3146 (the GitHub release 2026-12-07) and the stable toolchain 1.100.1 on linux-aarch64 recorded the cases the
design rests on (`modules/editors/rust-editor/src/test/resources/rust-analyzer/`, with `contracts.md`):
- rust-analyzer never asks for `workspace/configuration` at the start: it reads its settings from
  `initializationOptions` only. After a `workspace/didChangeConfiguration` it asks for its section `rust-analyzer` and
  uses the answer (`roots-only-status.jsonl`, L249–L254).
- It loads the Cargo project of its working folder when it gets no root and no folders, and each folder of a
  `workspace/didChangeWorkspaceFolders` (`workspace-folders.jsonl`). It registers its own watchers for the manifests
  and reloads on a `Cargo.toml` change (`cargo-toml-change.jsonl`).
- Loading runs project code: `cargo metadata` follows `.cargo/config.toml` (a `rustc` wrapper), and build scripts and
  proc macros are built and run. It downloads the crates the lock file names, and rust-src through rustup when it
  is missing (rustup's own install, with nothing in the LSP traffic; offline it only warns).
- Native diagnostics come by pull; the check (`cargo check` or clippy) runs on load and on save and pushes its
  diagnostics (`edit-and-save.jsonl`), which ADR 0148 already keeps apart.
- The check shares the target folder's lock with the user's own `cargo build` and waits for it
  (`check-blocked-by-build.jsonl`); with `cargo.targetDir: true` it builds in `target/rust-analyzer` and ends at once
  (`check-beside-build.jsonl`, L246–L258). A running check outlives the server's exit.
- With `experimental.serverStatusNotification` declared it sends `experimental/serverStatus`
  `{health: ok|warning|error, quiescent, message}` instead of its warning and error messages: quiescent is false while
  it loads and again on every reload; a missing cargo or a failed load is a warning or error with a message
  (`no-cargo-status.jsonl`, `roots-only-status.jsonl`). That an outdated toolchain is one too is inferred, not
  recorded: `old-toolchain.jsonl` was recorded without the status and has only its `showMessage`. While a load runs
  the health may still be the earlier one's: right after the first folder is added the empty start's error stays
  until the fetch ends (`roots-only-status.jsonl` L18, L35).

## Decision
1. **The pinned download, not the toolchain's component.** rust-analyzer comes as a server tool of ADR 0159: the
   GitHub release Thoreau was tested with, downloaded on a click into `~/.sluide/tools/rust-analyzer`, updates and
   rollback on a click, or an executable the user sets. rustup's `rust-analyzer` component would follow each
   toolchain's own release (older on a pinned toolchain), may be missing, and its proxy installs on first use; the
   pinned build behaves as recorded. It supports toolchains of the last year (older ones get a warning).
2. **The user's cargo.** rust-analyzer runs with the environment of the cargo `rust-common`'s `CargoToolchains` finds
   for the window (the cargo path setting, the login shell, `CARGO_HOME`, `~/.cargo/bin`, Homebrew), with
   `RUSTUP_AUTO_INSTALL=0` (also when none is found and Thoreau's own `PATH` is used) so that a `rust-toolchain.toml`
   installs no toolchain. The lookup blocks, so it runs in
   `command(projectFolder)` at each start, off the FX thread; the spec keeps its result for the notice. Without a
   cargo rust-analyzer starts all the same: it reports the failed load as its status, and the notice "Rust toolchain
   not found" offers **Install Rust…** (rustup's install command in a terminal) and **Retry** (forget the lookup,
   which restarts the server). A missing command would have left the editor with the server's "not installed" state, and the editor
   shows a served file's environment notice only while its server runs. Every forget of the lookup (that Retry, the Cargo view's
   Retry, a new cargo path) notifies both sides through `CargoToolchains.onForget`: the `RustSession` restarts the
   server once per forget, which looks for cargo again and replaces the spec's stored lookup, and the `CargoSession`
   resets its roots without cargo. A new rust-analyzer path restarts it as every server tool does.
3. **Trust before the start.** The spec runs project code and names the cargo trust check (`CargoTrustCheck`, one entry
   per Cargo workspace): rust-analyzer starts only once it allows the folder, because the load runs build scripts and
   proc macros and follows `.cargo/config.toml`. The downloads of a trusted load (the crates of the lock file, rust-src
   through rustup) are an exception to "no fetch without a click", as the trusted Java import's are (ADR 0179).
   The fingerprint also hashes `rust-analyzer.toml` (rust-analyzer reads it, as the spike recordings show) like the
   `rust-toolchain*` files. The prompt says what runs: rust-analyzer its build scripts and proc macros, cargo follows
   its config (the Cargo view's `cargo metadata --no-deps` runs no build scripts but honours a `rustc` wrapper). A
   Cargo file saved in Thoreau sets a flag that makes the Cargo view's next load of any root run `recheck` instead of
   `allows` (ADR 0216). rust-analyzer itself is not covered by it: a restart (Restart, either Retry, a new cargo path)
   runs a saved config under the existing trust decision, because the server's gate uses `awaitAllows` and a running
   server is not stopped when the state becomes Ask.
4. **The check beside the user's build.** The options are `cargo.targetDir: true` and the check command of the Rust
   settings (`checkOnSave` with `check.command` `check` or `clippy`, or `checkOnSave: false`), in
   `initializationOptions` and as the answer to every configuration request. A changed check command is sent as a
   configuration change; nothing restarts.
5. **Folders mode with an empty working folder.** `WorkspaceFolderMode.ROOTS_ONLY` (ADR 0179): each Cargo workspace
   (`CargoRoots`: the package root, or the workspace above it that does not exclude it) becomes a workspace folder as
   its first file opens, if the trust check's walk covers it (`CargoCoverage`). The server's working folder is an empty
   folder per window folder, `~/.sluide/cache/rust-analyzer/<hash>`; it stays, empty. Measured (0.3.3146, the
   `stopper-*` recordings): rust-analyzer started without folders also loads the nearest `rust-project.json`,
   `.rust-project.json` or `Cargo.toml` above its working folder (a crate two folders above it was loaded, checked and
   built into its `target/rust-analyzer`), so such a file in `~/.sluide/cache`, `~/.sluide`, the home folder or above
   would load without a trust question (a `rust-project.json` can name proc-macro libraries). So before every start the
   spec makes `~/.sluide/cache/rust-analyzer` hold a stopper (`StopperCrate`): a `rust-project.json` that names no
   crates (`{"crates": []}`), and a crate: `Cargo.toml` with the package `sluide-empty` 0.0.0, `publish = false`,
   `[lib] path = "lib.rs"` and an empty `[workspace]`, and an empty `lib.rs` (no build script, no dependencies). The
   crate alone stopped a `Cargo.toml` above but not a `rust-project.json` or `.rust-project.json`; with the empty
   project beside it none of the three above was loaded, the start ended ok and quiescent without a check, and with a
   project folder added only the project's check ran. A `rust-analyzer.toml` above the working folder was not read
   (one in the working folder itself was); other files above were not measured. A file with other content, a link or
   anything else in the place of one of the stopper's files is replaced through a temporary file and an atomic move;
   when that fails the spec gives no command and logs why, so rust-analyzer does not start. The gate (ADR 0160) serves only Rust files below a Cargo root: rust-analyzer knows nothing of
   the others, and a root the trust check did not see is never loaded. A `Cargo.toml` that appears or goes re-resolves the open files
   below it; rust-analyzer's own watchers reload a changed manifest.
6. **Status through `serverStatus`.** The client declares the notification; `RustSession`, the spec's session
   extension, keeps the latest status as sent, from the server's first added folder on (the statuses before it are the
   stopper's load, or without it the empty start's "Failed to discover workspace"), drops it when the server stops or a new one connects, and makes the
   editors ask again. The status line of a Rust file says `Cargo <name>` (the `[package]` name, else the folder's),
   ` · loading…` while not quiescent, and once quiescent ` · ⚠` on a warning or error, with the message in the tooltip
   (its Markdown links as their text, at most 500 characters); a click selects the root. rust-analyzer has one status
   for all it loaded, so every Cargo folder's line shows the same.
7. **Stop.** The server's stop kills the processes it started (ADR 0142), so a running check ends with it.
8. **`self` and `Self`** (rust-analyzer's `selfKeyword` and `selfTypeKeyword`) are coloured as Python's `self`.

## Consequences
- Rust gets the editor features of the foundation (navigation, completion, hover, diagnostics, quick fixes, rename,
  file structure, semantic colours) for files of covered Cargo projects; definitions into the registry's sources or the
  standard library open read-only (ADR 0150, `CARGO_REGISTRY`, `CARGO_GIT`, `RUST_STANDARD_LIBRARY`).
- Known limits: library files outside the project get no code intelligence (servers serve only the project folder);
  `.rs` files outside a Cargo package get none (rust-analyzer would need them as `detachedFiles` in the
  `initializationOptions`, [rust-later.md](../ideas/rust-later.md)); the status is per server, not per folder, and a
  warning or error shows only once the server is quiescent, so a load's progress hides a failure until it ends.
- A project without a `Cargo.toml` when the trust check ran is clean, so a crate that arrives later (a pull) loads
  without a question ([safety.md](../safety.md), known deviations), as Gradle's wrappers do.
- The working folders under `~/.sluide/cache/rust-analyzer` stay (empty), beside the stopper; each start loads its
  empty project, which builds and checks nothing.
- The fakes replay the recordings (`ReplayedRustAnalyzer`); `RustAnalyzerRealTest` runs the real server on demand
  (`SLUIDE_TEST_RUST_ANALYZER`, [testing.md](../testing.md)).
