# libtest plain-output fixtures

Recorded 2026-12-19 on Linux arm64 with cargo/rustc 1.100.1 (stable), rustc 1.103.0-nightly (f80689d74 2026-12-18)
for the bench files, by `scripts/run.py <fixture> <cwd> '<line>'`: `bash -c '<line>'` with stdout and stderr in ONE
pipe (as `ProcessBuilder.redirectErrorStream(true)`), stdin `/dev/null`, no tty, `CARGO_TERM_COLOR=never`, `CARGO_HOME`
a scratch folder. `${PROJECT}` is the workspace root (`ws/`: members `demo`, `other`; `extra/`: members `crash`,
`broken`, `slow`, `many`), `${SCRATCH}` the scratch folder. Thread ids in panic lines (`thread 'x' (10036)`), hashes
and `finished in` times differ per run. Exit code is cargo's. Columns: fixture, cwd, command line, exit code.

| fixture | cwd | command | exit | what it shows |
|---|---|---|---|---|
| lib-show-output.txt | ws | `cargo test -p demo --lib -- --show-output` | 101 | Compiling/Finished/Running lines; `ignored, slow`; `- should panic ... ok/FAILED`; `successes:` with `---- name stdout ----` blocks (prints, should_panic's panic message), `failures:` blocks (assert_eq message, left/right, stdout+stderr prints, spawned thread's panic `thread '<unnamed>'`), name lists, `test result: FAILED. 7 passed; 4 failed; 2 ignored; ...`, `error: test failed, to rerun pass `-p demo --lib`` |
| lib-nocapture.txt | ws | `... --lib -- --nocapture` (rust-analyzer's default) | 101 | prints and panic messages interleaved with `test ... ok` lines, no per-test blocks |
| lib-default-capture.txt | ws | `... --lib` | 101 | no `successes:` section; failures only |
| bins.txt | ws | `--bins` | 0 | `unittests src/main.rs`, `unittests src/bin/tool.rs` |
| lib-bins.txt | ws | `--lib --bins` | 101 | lib fails: cargo stops, the bins never run (no --no-fail-fast) |
| integration-api.txt | ws | `--test api` | 0 | suite `tests/api.rs`, names without crate prefix (`api_works`, `nested::api_nested`) |
| integration-all-quoted.txt | ws | `--test '*'` | 0 | `tests/api.rs` and `tests/sub/main.rs` (`helper::helper_test`) |
| doc.txt | ws | `--doc` | 0 | `Doc-tests demo`, names `demo/src/lib.rs - add_one (line 6)`, `demo/src/lib.rs - Thing::double (line 18)` |
| doc-from-package-dir.txt | ws/demo | `cargo test --doc -- --show-output` | 0 | the same names from the package folder |
| filters-exact.txt | ws | `-- tests::it_works tests::prints tests::fails --exact --show-output` | 101 | several exact filters: 3 tests, `10 filtered out` |
| workspace.txt | ws | `cargo test --workspace -- --show-output` | 101 | stops after demo's failing lib: other, bins, tests, doc tests never run |
| workspace-no-fail-fast.txt | ws | `--workspace --no-fail-fast` | 101 | all suites; two `unittests src/lib.rs` (demo's and other's, told apart only by `target/debug/build/<pkg>/…`), `Doc-tests demo`, `Doc-tests other`, final `error: 1 target failed:` + `` `-p demo --lib` `` |
| two-packages.txt | ws | `-p demo -p other --no-fail-fast` | 101 | as above |
| substring-filter.txt | ws | `--workspace --lib -- a::b:: --show-output` | 0 | the filter also runs other's `x::a::b::tests::it_works` |
| ra-single-test-args.txt | ws/demo | rust-analyzer's args, `--show-output` for `--nocapture` | 0 | `--include-ignored` runs the `#[ignore = "slow"]` test; the Running path is ABSOLUTE (cwd the package) |
| ra-crate-root-empty-filter.txt | ws/demo | `-- '' --show-output` (the crate root's `test-mod `) | 101 | the empty filter runs all |
| crash-exit.txt | extra | `-p crash -- tests::exits tests::before --show-output` | 3 | `process::exit(3)`: no line for the test, `error: test failed`, `Caused by:` `process didn't exit successfully: ... (exit status: 3)`, `note: test exited abnormally`; no `test result:`; cargo exits 3 |
| crash-abort.txt | extra | `tests::aborts tests::before` | 101 | `abort()`: `(signal: 6, SIGABRT: process abort signal)`; not even `before`'s line |
| crash-exit-alone.txt | extra | `tests::exits --exact` | 3 | as crash-exit, one test |
| compile-error.txt | extra | `-p broken` | 101 | `error[E0308]` with ` --> broken/src/lib.rs:2:5` (workspace-relative), `error: could not compile`; no Running line |
| many-parallel.txt | extra | `-p many -- --show-output` (60 tests × 20 stdout + 20 stderr lines of 200+ chars, 6 fail) | 101 | 2400 print lines, none broken, each inside its own test's block (`scripts/check_many.py`) |
| many-parallel-nocapture.txt | extra | `-- --nocapture` | 101 | 300 broken lines, a result line broken: `test t07 ... t11 err line 7FAILED` |
| slow-over-60s.txt | extra | `-p slow -- --show-output`, `SLEEP_SECS=65` | 0 | `test sleeps_long has been running for over 60 seconds` then `test sleeps_long ... ok` |
| bench-stable.txt | ws | `cargo bench -p demo --bench bb` | 101 | `error[E0554]: #![feature] may not be used on the stable release channel` |
| bench-nightly.txt | ws | `cargo +nightly bench -p demo --bench bb` | 0 | `Running benches/bb.rs (target/release/…)`, `test bench_add ... bench:           0.42 ns/iter (+/- 0.10)`, `1 measured` |
| bench-nightly-ra-args.txt | ws/demo | rust-analyzer's bench args, `--show-output` | 0 | as above, `successes:` empty |
| test-includes-bench-nightly.txt | ws | `cargo +nightly test -p demo --bench bb` | 0 | a bench run by `cargo test` is `test bench_add ... ok` |
| standalone-package.txt | single | `cargo test --no-fail-fast -- --show-output` | 101 | a package that is its own workspace: panic at `src/lib.rs:12:5`, `src/a/c/mod.rs:5:9`, `Doc-tests single_pkg` (crate name, package `single-pkg`), `src/lib.rs - one (line 3)` |
| workspace-member-from-package-dir.txt | ws/demo | `cargo test --lib -- tests::fails --exact --show-output` | 101 | panic path still `demo/src/lib.rs:38:9`; Running path absolute |
| ra-module-filter-a.txt | ws/demo | `cargo test --package demo --lib -- a --show-output` (rust-analyzer's `test-mod a` args) | 101 | the bare substring `a` runs 10 of 13 tests (`tests::fails`, `tests::panics`, …), not module `a` |
| module-filter-colons.txt | ws/demo | `-- a:: --show-output` | 0 | exactly module `a`'s 3 tests |
| bench-padded.txt | pad | `cargo +nightly bench --no-fail-fast -- --show-output` | 0 | recorded 2026-12-20 (rustc 1.103.0-nightly) with a scratch crate `pad`: two benches of different name lengths; libtest pads the shorter name to the longest (`test b_a                ... bench: …`) |
| test-bench-padded.txt | pad | `cargo +nightly test --no-fail-fast --bench bb -- --show-output` | 0 | the same benches under `cargo test`: `ok`, names not padded |
| doc-modes.txt | pad | `cargo +nightly test --no-fail-fast --doc -- --show-output` | 0 | doc tests with modes: `- compile` (`no_run`), `- compile fail` (`compile_fail`) stay in the name libtest prints; `should_panic` prints no suffix |
