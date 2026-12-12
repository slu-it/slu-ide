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
- `old-toolchain.jsonl`: `single` with `RUSTUP_TOOLCHAIN=1.92.0`: two warnings about the outdated toolchain.

Recorded for this package (2026-12-12) as Thoreau starts rust-analyzer: folders mode (no root, no folders, an empty
working folder), `experimental.serverStatusNotification` declared, Thoreau's options as `initializationOptions`
(`cargo.targetDir` true, the check on save `check`):

- `roots-only-status.jsonl`: project `plain` (no dependencies): the folder added, main.rs opened, the load to
  quiescent, a hover; the check command changed to clippy (`didChangeConfiguration`, answered with the new options),
  a save; a feature added to Cargo.toml (`didChangeWatchedFiles`), the reload to quiescent.
- `check-beside-build.jsonl`: project `slow` (its build script sleeps 25 s), the user's `cargo build` running in
  `target/debug` while main.rs is saved: the check in `target/rust-analyzer` ends at once (in the spike, without
  `cargo.targetDir`, it waited for the build's lock).
