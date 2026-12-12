# Rust: rust-analyzer

**Module:** `modules/editors/rust-editor` (package `dev.sluide.editors.rust`: `RustFileViewer`, `RustAnalyzerSpec` with
its session `RustSession`, `RustAnalyzerTool` with the pin, `RustAnalyzerInstaller`, `RustAnalyzerUpdates` and
`RustSettings` over the shared server-tool layer of `modules/server-tools`; the page in
`dev.sluide.editors.rust.settings`), with the cargo lookup, the Cargo roots and the trust check of
`modules/rust-common`; decisions in [ADR 0215](../adr/0215-rust-via-rust-analyzer.md) and
[ADR 0159](../adr/0159-shared-server-tool-layer.md)

`Cargo.toml` opens in the Cargo view, with the workspace's packages and their runs: [cargo.md](cargo.md).

Rust code intelligence comes from [rust-analyzer](https://rust-analyzer.github.io/), run through the language-server
client of [ADR 0142](../adr/0142-language-server-foundation.md) for `.rs` files of Cargo projects inside the project
folder; the editor features are described in [code-intelligence.md](code-intelligence.md). `self` and `Self` are
coloured as Python's `self`. Definitions in the crates cargo downloaded and in the standard library's sources open
read-only ([library-code.md](library-code.md)).

## Install and settings
- Settings → Languages → Rust: rust-analyzer is downloaded from GitHub only on **Install** or **Update** (the release
  Thoreau was tested with), with updates and rollback on a click, or an own executable as custom path
  (`rust.analyzer.path`) ([external-artifacts.md](../external-artifacts.md)). A new path restarts the server.
- **Cargo** (`rust.cargo.path`): empty, Thoreau looks for cargo in the login shell's `PATH`, `$CARGO_HOME/bin`,
  `~/.cargo/bin` and Homebrew, once per window; rust-analyzer runs with that toolchain's environment. A changed path
  restarts the server and also makes the Cargo view look again.
- **Check on save** (`rust.check.command`): `cargo check` (default), `cargo clippy` or Off. The check runs on load and
  on each save and builds in `target/rust-analyzer`, so it never waits for the user's own `cargo build`. A change
  takes effect at the next save, without a restart.

## Projects
- Each Cargo workspace is a workspace folder of rust-analyzer, added as its first file opens: the package root (the
  nearest folder with a `Cargo.toml`), or the workspace above it whose members include it. Members of one workspace
  share it; sibling crates get one each. A `Cargo.toml` that appears or goes re-resolves the open files.
- rust-analyzer watches the manifests itself: a saved `Cargo.toml` (a new dependency) reloads the project.
- Rust files outside a Cargo package, and packages the trust check did not see (below a hidden, `target`,
  `node_modules`, `build` or `out` folder or a symbolic link, more than 8 folders deep), get no code intelligence.
- **Status line** below the text: `Cargo <name>` (the package name of the root's `Cargo.toml`, else the folder name),
  `· loading…` while rust-analyzer loads or reloads, and once it is done `· ⚠` with its message in the tooltip on a
  warning or error (an outdated toolchain, a failed load). rust-analyzer has one status for everything, so every Cargo folder shows the
  same. A click reveals the root in the explorer.

## Trust and the network
- Loading a Cargo project runs its build scripts and proc macros and follows `.cargo/config.toml`, so rust-analyzer
  starts only once the folder is trusted for Cargo ("Cargo builds in …", one entry per Cargo workspace whose
  `.cargo/config`, `rust-toolchain` and `rust-analyzer.toml` files are part of what is trusted; [project-trust.md](project-trust.md)).
- A trusted load downloads the crates of the lock file and, when missing, the standard library's sources (rustup's
  rust-src) without a click ([safety.md](../safety.md)).

## Without a toolchain
- Without cargo, rust-analyzer starts but cannot load: the notice **"Rust toolchain not found"** shows above Rust files
  of a Cargo project, with **Install Rust…** (rustup's install command in a terminal tab) and **Retry** (looks for
  cargo again and restarts the server). Retry in the Cargo view reaches both as well, and a new cargo path too: one
  restart per forget.
- A `rust-toolchain.toml` naming a toolchain that is not installed installs nothing (`RUSTUP_AUTO_INSTALL=0`): the
  load fails with rustup's message in the status.

## Limits
- No inlay hints, no files outside a Cargo package, no Cargo.toml completion, no Run or Test from the gutter
  ([rust-later.md](../ideas/rust-later.md)).
- rust-analyzer reloads on saved `Cargo.toml`, `Cargo.lock` and `.rs` files (it watches those itself). A changed
  `.cargo/config.toml` or `rust-toolchain.toml` takes effect after **Restart rust-analyzer Language Server** (context menu).
- The server's working folder is an empty folder per window folder under `~/.sluide/cache/rust-analyzer`; it stays.
  That folder also holds an empty project (a `rust-project.json` without crates and the crate `sluide-empty`), written
  again before each start, so that rust-analyzer does not load a `rust-project.json`, `.rust-project.json` or
  `Cargo.toml` from a folder above it (`~/.sluide`, the home folder); if it cannot be written, rust-analyzer does not
  start.
