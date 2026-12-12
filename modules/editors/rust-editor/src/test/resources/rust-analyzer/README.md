# rust-analyzer recordings

rust-analyzer 0.3.3146-standalone (the GitHub release 2026-12-07 Thoreau pins, aarch64-unknown-linux-gnu), stable
toolchain 1.100.1, rustup 1.29.3, Linux arm64. Each file is one session recorded with
`.claude/scripts/record-lsp.sh --placeholder <project>=PROJECT ... <case>.jsonl -- <rust-analyzer>`; the client sent
Thoreau's `initialize` (its baseline capabilities). `contracts.md` lists per file what went in and out, with line
numbers, and what never arrived; `ReplayedRustAnalyzer` replays them. Every session ended with shutdown and exit, exit
code 0.

Recorded in the spike (2026-12-12), with `rootUri` and the workspace folder the project, the project folder as working
folder, no `initializationOptions` and no `experimental` capabilities unless noted:

- `load-single.jsonl`: project `single` (serde derive, anyhow, a build script): open main.rs, wait for the check, two
  hovers, a definition into std and one into a dependency, semantic tokens, document symbols.
- `edit-and-save.jsonl`: `single`: a type error typed (pull diagnostics), saved (the check pushes its diagnostics),
  fixed and saved again (the push clears them).
- `workspace-folders.jsonl`: project `mono` in folders mode (no root, no folders, an empty working folder): open a
  file, add its package as a folder, open another, add its package, remove the first; hovers in between.
- `cargo-toml-change.jsonl`: `single`: a dependency added to Cargo.toml on disk, `didChangeWatchedFiles`, the reload,
  completion during and after it.
- `rename-and-code-action.jsonl`: project `ws` (two members): prepare and rename a method used across members, a code
  action importing `HashMap` and its resolve.
- `no-cargo.jsonl`: `single` with neither cargo nor rustup on the `PATH` and an empty `HOME`: the failed load.
- `no-cargo-status.jsonl`: as `no-cargo`, the client declaring `experimental.serverStatusNotification`: the failed
  load as `experimental/serverStatus`.
- `failing-request.jsonl`: `single`: requests that fail (an inlay hint past the end, hovers on a missing file and on
  one of another project, positions past the end, an unknown method).
- `check-blocked-by-build.jsonl`: project `slow` (its build script sleeps 25 s), default options: the user's
  `cargo build` holds the target folder's lock while main.rs is saved; the check waits for it.
- `old-toolchain.jsonl`: `single` with `RUSTUP_TOOLCHAIN=1.92.0`: two warnings about the outdated toolchain.

Recorded for this package (2026-12-12) as Thoreau starts rust-analyzer: folders mode (no root, no folders, an empty
working folder), `experimental.serverStatusNotification` declared, Thoreau's options as `initializationOptions`
(`cargo.targetDir` true, the check on save `check`):

- `roots-only-status.jsonl`: project `plain` (no dependencies): the folder added, main.rs opened, the load to
  quiescent, a hover; the check command changed to clippy (`didChangeConfiguration`, answered with the new options),
  a save; a feature added to Cargo.toml (`didChangeWatchedFiles`), the reload to quiescent.
- `check-beside-build.jsonl`: project `slow` (its build script sleeps 25 s), the user's `cargo build` running in
  `target/debug` while main.rs is saved: the check in `target/rust-analyzer` ends at once (without
  `cargo.targetDir` it waited for the build's lock: `check-blocked-by-build`).

## The stopper crate (ADR 0215, decision 5)

Recorded for this package (2026-12-12) as Thoreau starts rust-analyzer (folders mode, `serverStatus` declared,
Thoreau's options), with no folder added: the working folder `${CWD}` lies in `${STOPPER}` (Thoreau's
`~/.sluide/cache/rust-analyzer`), two folders below `${PARENT}`, which holds a crate's `src/main.rs` with the function
`parent_marker_fn` and one project file. Each session asks `workspace/symbol` for that function: an answer means the
crate above was loaded. "crate" is the stopper `Cargo.toml` and `lib.rs` alone, "full" the stopper as Thoreau writes
it, with `rust-project.json` `{"crates": []}` beside them.

- `stopper-none-parent-cargo.jsonl`: no stopper, a `Cargo.toml` above: loaded, checked, built.
- `stopper-crate-parent-cargo.jsonl`: the stopper crate, a `Cargo.toml` above: not loaded.
- `stopper-crate-parent-rust-project.jsonl`, `stopper-crate-parent-dot-rust-project.jsonl`: the stopper crate, a
  `rust-project.json` or `.rust-project.json` above (naming that crate): loaded, the stopper not.
- `stopper-crate-cwd-ratoml.jsonl`, `stopper-crate-parent-ratoml.jsonl`: the stopper crate, a `rust-analyzer.toml`
  with `check.overrideCommand` in the working folder (read: a warning about the field) or above (no warning: not read).
- `stopper-full-parent-cargo.jsonl`, `stopper-full-parent-rust-project.jsonl`,
  `stopper-full-parent-dot-rust-project.jsonl`, `stopper-full-parent-ratoml.jsonl`: the full stopper, each kind of
  file above: none loaded or read, the status ok and quiescent, no check.

Not recorded: with the full stopper and a project folder added, the status went loading and back to ok, and only the
project's check ran.
