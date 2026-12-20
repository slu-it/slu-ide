# rust-analyzer runnables recordings

rust-analyzer 0.3.3146-standalone (aarch64-unknown-linux-gnu, the release Thoreau pins), stable toolchain 1.100.1
(cargo 1.100.1), rustup 1.29.4, Linux arm64, recorded 2026-12-19. Each file is one session recorded with
`.claude/scripts/record-lsp.sh --placeholder ${SCRATCH}=SCRATCH --placeholder ${PROJECT}=PROJECT --placeholder
~/.rustup=RUSTUP <case>.jsonl -- ${SCRATCH}/bin/rust-analyzer` by `scripts/lspclient.py <scenario>`, the client sending
Thoreau's `initialize` (L1 of rust-editor's `roots-only-status.jsonl` verbatim: folders mode, no root, no folders,
`experimental.serverStatusNotification`, options `cargo.targetDir` true, check on save `check`), the working folder an
empty folder, the workspace `${PROJECT}` (members `demo`, `other`) added by `didChangeWorkspaceFolders`. Environment:
`CARGO_HOME` a scratch folder, `~/.cargo/bin` first on `PATH`, `RUSTUP_AUTO_INSTALL=0`. Every session ended with
shutdown and exit, record-lsp exit code 0. `contracts.md` lists per file what went in and out, with line numbers.
`RunnablesJsonTest` reads the answers (ADR 0217). `ReplayedRunnables` replays them as rust-analyzer's answers to
`experimental/runnables` (`RustTestsContributionUiTest`), keyed by the `in` messages: a request for a file before or
after its `didOpen`, after n of its `didChange`s and after m reloads the test let happen (the `experimental/serverStatus`
notifications after a `workspace/didChangeWatchedFiles` up to the quiescent one) gets the recorded answers (results or
errors) to the requests at the same point, in order, the last one again; it starts with the capabilities of the recorded `initialize` answer
(incremental sync).

- `runnables-files.jsonl` (`files`): all 11 files opened, after quiescent `experimental/runnables` without a position
  for each: lib.rs (inline `mod tests`, doc tests on a fn and a method, tokio, should_panic, ignore), `src/a.rs`,
  `src/a/b.rs`, main.rs, `src/bin/tool.rs`, `tests/api.rs`, `tests/sub/main.rs`, `tests/sub/helper.rs`,
  `examples/ex.rs`, `benches/bb.rs`, `other/src/x/a.rs`.
- `runnables-positions.jsonl` (`positions`): lib.rs with positions on 14 lines, then a.rs, main.rs, api.rs.
- `runnables-early.jsonl` (`early`): a request together with the folder add and didOpen, one during indexing, an
  unopened file (`src/a/b.rs`) with and without a position, a didChange inserting 3 lines with the request right
  behind it, a didChange inserting a test with the request right behind it.
- `runnables-startup.jsonl` (`startup`, recorded 2026-12-20): Thoreau's order for a file open as the server starts,
  the request right after `initialized`, before the folder add and the didOpen; then asked again 1 s later.
- `runnables-opened.jsonl` (`opened`, `OPEN_AFTER=2`, recorded 2026-12-20): main.rs opened 2 s after `initialized`
  with the folder add right before its didOpen, as Thoreau's roots-only mode sends them; asked at once and every 0.5 s
  until 3 s after the quiescent status. No test replays its answers: it records what rust-analyzer answers there;
  `RunnablesJsonTest` reads only its statuses (a listener made during the load hears its end). It does not reproduce by itself the real app's 45 s without ▶; that came from
  the retry waits against the load's length, which a fake keyed by counts cannot replay.
- `runnables-reload.jsonl` (`reload`, `MIDWAY=1 STEP=0.03 SETTLE=15`, recorded 2026-12-20): main.rs opened after the
  load, then demo's Cargo.toml names its binary `renamed` (`didChangeWatchedFiles`); asked every 30 ms until 1 s after
  the reload's quiescent status.
- `runnables-cold-burst.jsonl` (`burst`): `target/rust-analyzer` deleted first; a request every 100 ms from the folder
  add to quiescent without waiting for answers.
- `runnables-capability.jsonl` (`capability`): runnables, `experimental/discoverTest` and `textDocument/codeLens` with
  Thoreau's capabilities unchanged.
- `runnables-show-output-option.jsonl` (`files`, `EXTRA_OPTIONS='{"runnables":{"extraTestBinaryArgs":["--show-output"]}}'`):
  a VARIANT of Thoreau's options (initializationOptions and configuration answers): as `runnables-files`.
- `runnables-nightly-bench.jsonl` (`bench`, `RUSTUP_TOOLCHAIN=nightly`, rustc 1.103.0-nightly f80689d74 2026-12-18,
  minimal profile): benches/bb.rs and lib.rs after quiescent.
