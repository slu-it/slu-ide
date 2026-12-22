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

## Running tests
Tests run in the [Tests tab](tests.md), through the user's cargo, in the Cargo workspace root, one run at a time.

In a Rust editor, once rust-analyzer serves the file and has loaded the workspace, a green ▶ in the gutter marks each
test, test module, doc test, benchmark and `fn main` on the line of its name; its tooltip says what it runs, a click
runs it without moving the caret. The editor's context menu offers the same for the innermost of them that holds the
clicked line ("Run Test it_works", "Run Tests in Module tests", "Run Doc Test Foo::bar", "Run Benchmark name",
"Run demo"), then **Run Tests in File**, which runs what the table below says for the file. After an edit the ▶ stay on
their lines until rust-analyzer answers again, half a second after typing stops. While rust-analyzer still loads
the workspace it is asked again, after 1, 2, 4, 8 and 16 seconds and then every 16 seconds, so the ▶ appear once it
has loaded, and once more each time it has finished loading again (e.g. after a change of `Cargo.toml`). A `fn main`
runs in a terminal tab named "Run <bin>", after asking about the unsaved files of its workspace as a test run does
(Save and Run, Run Saved Version, Cancel is the default), reused per binary: a tab of
that name whose command has ended is replaced by the new run, on its side and selected (at the end of that side, not at the old tab's index);
one that still runs asks "<name> is still running. Stop it and run again?" first (Stop and Run, Cancel is the
default). Only tabs this path opened are reused, and only while they are open. Install Rust… of the Cargo view and of
the Tests tab's notice reuses its "Install Rust" tab the same way; the editor banner's does not. The explorer's
context menu has **Run Tests** on a `.rs` file inside a Cargo package (after Run) and on a folder that is or lies
inside one (after New HTTP Client Setup), with the same mapping as below; the items are absent elsewhere. A folder that
is also in a Python project has **Run Rust Tests** instead, beside **Run Python Tests** ([python.md](python.md#running-tests)).

A run is `cargo test --no-fail-fast <what> -- [filter] --show-output`, so a failing test does not stop the other
test binaries and the output of passing tests is kept; a single test (▶ on it) adds `--exact --include-ignored` to
the filter, and a benchmark runs `cargo bench` instead. What a file or folder runs follows its place in the package:

| Path | Runs |
|---|---|
| the workspace root | `--workspace` |
| a package root | `-p pkg` |
| a folder of member packages (`crates/`) | `-p a -p b` (the members below it) |
| a target's root file (`src/lib.rs`, `src/main.rs`, `src/bin/x.rs`, `tests/api.rs`, `tests/sub/main.rs`, `examples/x.rs`, `benches/x.rs`) | that target: `--lib`, `--bin x`, `--test api`, `--example x`, `--bench x` (with its required `--features`) |
| `src/` | the library and the binaries |
| `src/bin/`, `tests/`, `examples/`, `benches/` | `--bins`, every integration test, `--examples`, `--benches` |
| `tests/sub/` (a target's own folder) | that target |
| a module file or folder (`src/a/b.rs`, `src/a/b/mod.rs`, `src/a/b/`) | the library (or the binary whose folder holds it) with the filter `a::b::` |
| anything else (`target/`, `build.rs`, `docs/`) | nothing: "No tests here." |

A run starts once the workspace is loaded, by the same session as the Cargo view (a load is started when there is none
or it is stale). When it cannot be loaded, the run says why instead: an untrusted folder says "Cargo is off until
the folder is trusted." with Review… (a folder trusted since then loads again), no cargo says "No cargo found." with
Install Rust… and Retry, and a failed load shows its message with Retry, which loads the workspace again and then runs.

Limits: libtest filters match substrings, so the filter `a::b::` also runs `x::a::b::…` of another module or package;
`#[path]` modules are mapped by where their file is; a library at the package root owns no module files; a folder that
holds several separate workspaces is not run.

## Limits
- No inlay hints, no files outside a Cargo package, no Cargo.toml completion ([rust-later.md](../ideas/rust-later.md)).
- rust-analyzer reloads on saved `Cargo.toml`, `Cargo.lock` and `.rs` files (it watches those itself). A changed
  `.cargo/config.toml` or `rust-toolchain.toml` takes effect after **Restart rust-analyzer Language Server** (context menu).
- The server's working folder is an empty folder per window folder under `~/.sluide/cache/rust-analyzer`; it stays.
  That folder also holds an empty project (a `rust-project.json` without crates and the crate `sluide-empty`), written
  again before each start, so that rust-analyzer does not load a `rust-project.json`, `.rust-project.json` or
  `Cargo.toml` from a folder above it (`~/.sluide`, the home folder); if it cannot be written, rust-analyzer does not
  start.
