# Fake contracts (generated from the recordings by scripts/contract.py, notes by hand; line numbers are lines of <case>.jsonl)

Responses to the server's own requests (workDoneProgress/create, registerCapability, refresh requests) are the client's answers: result null; workspace/configuration (none came in these sessions) would be answered with the initializationOptions.

# contract: runnables-files  (278 lines; last line L278: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L8 response to server request id=0
- L12 response to server request id=1
- L13 response to server request id=2
- L14 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L17 textDocument/didOpen demo/src/lib.rs v1
- L18 textDocument/didOpen demo/src/a.rs v1
- L19 textDocument/didOpen demo/src/a/b.rs v1
- L20 textDocument/didOpen demo/src/main.rs v1
- L21 textDocument/didOpen demo/src/bin/tool.rs v1
- L22 textDocument/didOpen demo/tests/api.rs v1
- L23 textDocument/didOpen demo/tests/sub/main.rs v1
- L24 textDocument/didOpen demo/tests/sub/helper.rs v1
- L25 textDocument/didOpen demo/examples/ex.rs v1
- L26 textDocument/didOpen demo/benches/bb.rs v1
- L27 textDocument/didOpen other/src/x/a.rs v1
- L32 response to server request id=4
- L40 response to server request id=5
- L43 response to server request id=6
- L49 response to server request id=7
- L53 response to server request id=8
- L93 response to server request id=9
- L96 response to server request id=10
- L101 response to server request id=11
- L106 response to server request id=12
- L121 response to server request id=13
- L130 response to server request id=14
- L135 response to server request id=15
- L136 response to server request id=16
- L137 response to server request id=17
- L141 response to server request id=18
- L144 response to server request id=19
- L151 response to server request id=20
- L152 response to server request id=21
- L153 response to server request id=22
- L156 response to server request id=23
- L249 response to server request id=24
- L253 response to server request id=25
- L254 experimental/runnables#2 demo/src/lib.rs
- L256 experimental/runnables#3 demo/src/a.rs
- L258 experimental/runnables#4 demo/src/a/b.rs
- L260 experimental/runnables#5 demo/src/main.rs
- L262 experimental/runnables#6 demo/src/bin/tool.rs
- L264 experimental/runnables#7 demo/tests/api.rs
- L266 experimental/runnables#8 demo/tests/sub/main.rs
- L268 experimental/runnables#9 demo/tests/sub/helper.rs
- L270 experimental/runnables#10 demo/examples/ex.rs
- L272 experimental/runnables#11 demo/benches/bb.rs
- L274 experimental/runnables#12 other/src/x/a.rs
- L276 shutdown#13
- L278 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x5 L4..L246
- window/workDoneProgress/create: x14 L5..L247
- workspace/semanticTokens/refresh: x3 L9..L148
- workspace/inlayHint/refresh: x3 L10..L149
- workspace/diagnostic/refresh: x4 L11..L252
- client/registerCapability: x2 L39..L92
- textDocument/publishDiagnostics: x1 L250..L250

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L30', 'L119'], ends ['L7', 'L38', 'L127'], 12 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L42', 'L95', 'L129'], ends ['L44', 'L97', 'L131'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L47', 'L99'], ends ['L91', 'L117'], 46 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L52'], ends ['L63'], 3 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L104', 'L139'], ends ['L107', 'L145'], 2 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L143', 'L155'], ends ['L147', 'L245'], 89 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L248'], ends ['L251'], 0 reports

## out: responses
- L2 response to L1 initialize
- L255 response to L254 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L257 response to L256 experimental/runnables: 6 runnables (4 with location) ['test-mod a', 'test a::a_direct', 'test-mod a::tests', 'test a::tests::a_inner', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L259 response to L258 experimental/runnables: 4 runnables (2 with location) ['test-mod a::b::tests', 'test a::b::tests::it_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L261 response to L260 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L263 response to L262 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run tool', 'test tool_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L265 response to L264 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test api_works', 'test-mod nested', 'test nested::api_nested', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L267 response to L266 experimental/runnables: 5 runnables (3 with location) ['test-mod ', 'test-mod helper', 'test sub_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L269 response to L268 experimental/runnables: 4 runnables (2 with location) ['test-mod helper', 'test helper::helper_test', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L271 response to L270 experimental/runnables: 3 runnables (1 with location) ['run ex', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L273 response to L272 experimental/runnables: 3 runnables (1 with location) ['bench bench_add', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L275 response to L274 experimental/runnables: 4 runnables (2 with location) ['test-mod x::a::b::tests', 'test x::a::b::tests::it_works', 'cargo check -p other --all-targets', 'cargo test -p other --all-targets']
- L277 response to L276 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L15 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L28 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L45 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L246 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}

## failure/absence notes (checked against the lines above)
- The folder was added (L16) and every file opened (L17..L27), before quiescent; the runnables were asked after `ok`/quiescent, one file at a time, without a position.
- Every answer ends with location-less package runnables (`cargo check -p <pkg> --all-targets`, `cargo test -p <pkg> --all-targets`, and for bins `cargo run -p demo`): no `location` key at all (L255, L261). A ▶/menu must skip them.
- `kind` is always `cargo`; `args.overrideCargo` null; `args.environment` is `{"RUSTC_TOOLCHAIN": "${RUSTUP}/toolchains/stable-…"}`; `workspaceRoot` `${PROJECT}`; `cwd` the package (`${PROJECT}/demo`) for test/doctest/bench/test-mod, the workspace root for `run …` and `cargo check` (L255, L261).
- Tests: `executableArgs` `[<path>, "--exact", "--nocapture", "--include-ignored"]` (L255); modules `[<path>, "--nocapture"]`; doc tests `[<name>, "--nocapture"]` with cargoArgs `test --doc --package demo` (no `--exact`); bench `["bench_add", "--exact", "--nocapture"]` with cargoArgs `bench --package demo --bench bb` (L273); `run` has `[]`. `--show-output` never appears.
- Labels: `test <path>`, `test-mod <path>`, `doctest <name>`, `bench <name>`, `run <bin>`; the crate root's module is `test-mod ` (trailing space, filter `""`) with targetRange = targetSelectionRange = the whole file (L255 lib.rs, L261 main.rs, L263 tool.rs, L265 api.rs, L267 sub/main.rs).
- targetRange starts at the first attribute or doc comment (it_works: range 29:4, `/// Passes.`; name at 31:7 = targetSelectionRange) (L255). Doc tests: targetSelectionRange == targetRange, starting at the first doc comment line, not the fn name (add_one 3:0-10:1, Thing::double 15:4-22:5) (L255). `fn main`: range 0:0-2:1, selection the name `main` 0:3-0:7 (L261).
- Module files: `src/a.rs` gets `test-mod a` over the whole file (L257) and lib.rs gets another `test-mod a` on the `pub mod a;` line (range 1:0-1:10, selection 1:8-1:9) (L255). `src/a/b.rs` (only an inline `mod tests`) gets NO `test-mod a::b` (L259); nor does `other/src/x/a.rs` for `x::a` or the inline `mod b` (L275): a module is runnable only with test fns of its own or more than one test submodule (behaviour measured; the rule read from rust-analyzer's source, not measured further).
- `examples/ex.rs`: only `run ex` (cargoArgs `run --package demo --example ex`) (L271). `tests/sub/main.rs`: target `--test sub`, plus `test-mod helper` on `mod helper;` (L267); `tests/sub/helper.rs` alone: `--test sub`, names `helper::…` (L269).
- `#[tokio::test]` is a `test` like `#[test]`: range from `#[tokio::test]` 79:4, selection the name on 80:13 (L255). `#[should_panic]`, `#[ignore]` tests: same shape, still `--include-ignored` (L255).
- `#[bench]` on stable: `bench bench_add` all the same (L273), although stable cannot compile it.
- No error answers; the session ended with shutdown (L276) and exit (L278), record-lsp exit 0.

---

# contract: runnables-positions  (268 lines; last line L268: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L11 response to server request id=0
- L12 response to server request id=1
- L13 response to server request id=2
- L14 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L17 textDocument/didOpen demo/src/lib.rs v1
- L22 response to server request id=4
- L30 response to server request id=5
- L33 response to server request id=6
- L39 response to server request id=7
- L43 response to server request id=8
- L79 response to server request id=9
- L82 response to server request id=10
- L87 response to server request id=11
- L92 response to server request id=12
- L97 response to server request id=13
- L106 response to server request id=14
- L111 response to server request id=15
- L113 response to server request id=16
- L114 response to server request id=17
- L119 response to server request id=18
- L120 response to server request id=19
- L126 response to server request id=20
- L127 response to server request id=21
- L128 response to server request id=22
- L131 response to server request id=23
- L221 response to server request id=24
- L225 response to server request id=25
- L226 experimental/runnables#2 demo/src/lib.rs pos 0:4
- L228 experimental/runnables#3 demo/src/lib.rs pos 6:4
- L230 experimental/runnables#4 demo/src/lib.rs pos 9:4
- L232 experimental/runnables#5 demo/src/lib.rs pos 18:4
- L234 experimental/runnables#6 demo/src/lib.rs pos 25:4
- L236 experimental/runnables#7 demo/src/lib.rs pos 26:4
- L238 experimental/runnables#8 demo/src/lib.rs pos 28:4
- L240 experimental/runnables#9 demo/src/lib.rs pos 29:4
- L242 experimental/runnables#10 demo/src/lib.rs pos 30:4
- L244 experimental/runnables#11 demo/src/lib.rs pos 31:4
- L246 experimental/runnables#12 demo/src/lib.rs pos 32:4
- L248 experimental/runnables#13 demo/src/lib.rs pos 79:4
- L250 experimental/runnables#14 demo/src/lib.rs pos 80:4
- L252 experimental/runnables#15 demo/src/lib.rs pos 84:4
- L254 textDocument/didOpen demo/src/a.rs v1
- L255 experimental/runnables#16 demo/src/a.rs pos 7:3
- L257 textDocument/didOpen demo/src/a.rs v1
- L258 experimental/runnables#17 demo/src/a.rs pos 0:3
- L260 textDocument/didOpen demo/src/main.rs v1
- L261 experimental/runnables#18 demo/src/main.rs pos 1:3
- L263 textDocument/didOpen demo/tests/api.rs v1
- L264 experimental/runnables#19 demo/tests/api.rs pos 8:3
- L266 shutdown#20
- L268 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x5 L4..L218
- window/workDoneProgress/create: x14 L5..L219
- workspace/semanticTokens/refresh: x3 L8..L123
- workspace/inlayHint/refresh: x3 L9..L124
- workspace/diagnostic/refresh: x4 L10..L224
- client/registerCapability: x2 L29..L78
- textDocument/publishDiagnostics: x1 L222..L222

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L20', 'L95'], ends ['L7', 'L28', 'L103'], 12 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L32', 'L81', 'L105'], ends ['L34', 'L83', 'L107'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L37', 'L85'], ends ['L77', 'L88'], 32 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L42'], ends ['L51'], 3 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L90', 'L115'], ends ['L93', 'L121'], 2 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L118', 'L130'], ends ['L122', 'L217'], 85 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L220'], ends ['L223'], 0 reports

## out: responses
- L2 response to L1 initialize
- L227 response to L226 experimental/runnables: 5 runnables (3 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L229 response to L228 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'test-mod tests', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L231 response to L230 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'test-mod tests', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L233 response to L232 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test-mod a', 'doctest Thing::double', 'test-mod tests', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L235 response to L234 experimental/runnables: 5 runnables (3 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L237 response to L236 experimental/runnables: 5 runnables (3 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L239 response to L238 experimental/runnables: 5 runnables (3 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L241 response to L240 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'test tests::it_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L243 response to L242 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'test tests::it_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L245 response to L244 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'test tests::it_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L247 response to L246 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'test tests::it_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L249 response to L248 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L251 response to L250 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L253 response to L252 experimental/runnables: 5 runnables (3 with location) ['test-mod ', 'test-mod a', 'test-mod tests', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L256 response to L255 experimental/runnables: 5 runnables (3 with location) ['test-mod a', 'test a::a_direct', 'test-mod a::tests', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L259 response to L258 experimental/runnables: 4 runnables (2 with location) ['test-mod a', 'test-mod a::tests', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L262 response to L261 experimental/runnables: 5 runnables (2 with location) ['test-mod ', 'run demo', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L265 response to L264 experimental/runnables: 4 runnables (2 with location) ['test-mod ', 'test-mod nested', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L267 response to L266 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L15 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L18 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L35 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L218 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}

## failure/absence notes (checked against the lines above)
- With a position, every `test-mod` of the file comes back wherever the position is (L227 at 0:4 lists `test-mod `, `test-mod a` (line 1) and `test-mod tests` (25..83)); tests, doc tests and `run` come back only when their targetRange holds the position (L229 at 6:4: `doctest add_one`; L241..L247 at 29..32: `test tests::it_works`; L235 at 25:4 `#[cfg(test)]`: no test). The location-less package runnables always come back.
- The answer is not "the innermost": Thoreau must pick the innermost itself (smallest targetRange holding the line) from the full list; a position adds nothing a client-side filter of the no-position answer does not give.
- L265 (api.rs 8:3): `test nested::api_nested` (range 8:4..) is left out at column 3: the filter is by offset, not by line.
- Session ended with shutdown and exit, record-lsp exit 0.

---

# contract: runnables-early  (253 lines; last line L253: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L11 response to server request id=0
- L12 response to server request id=1
- L13 response to server request id=2
- L14 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L17 textDocument/didOpen demo/src/lib.rs v1
- L18 experimental/runnables#2 demo/src/lib.rs
- L23 response to server request id=4
- L32 response to server request id=5
- L35 response to server request id=6
- L43 response to server request id=7
- L44 response to server request id=8
- L81 response to server request id=9
- L84 response to server request id=10
- L89 response to server request id=11
- L94 response to server request id=12
- L99 response to server request id=13
- L108 response to server request id=14
- L114 response to server request id=15
- L119 response to server request id=16
- L120 response to server request id=17
- L121 response to server request id=18
- L122 response to server request id=19
- L128 response to server request id=20
- L129 response to server request id=21
- L130 response to server request id=22
- L133 response to server request id=23
- L148 experimental/runnables#3 demo/src/lib.rs
- L222 response to server request id=24
- L226 response to server request id=25
- L227 experimental/runnables#4 demo/src/a/b.rs
- L229 experimental/runnables#5 demo/src/a/b.rs pos 9:4
- L231 textDocument/didChange demo/src/lib.rs v2
- L232 experimental/runnables#6 demo/src/lib.rs
- L236 response to server request id=26
- L237 response to server request id=27
- L238 response to server request id=28
- L240 experimental/runnables#7 demo/src/lib.rs
- L242 textDocument/didChange demo/src/lib.rs v3
- L243 experimental/runnables#8 demo/src/lib.rs
- L247 response to server request id=29
- L248 response to server request id=30
- L249 response to server request id=31
- L251 shutdown#9
- L253 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x5 L4..L219
- window/workDoneProgress/create: x14 L5..L220
- workspace/semanticTokens/refresh: x5 L8..L244
- workspace/inlayHint/refresh: x5 L9..L245
- workspace/diagnostic/refresh: x6 L10..L246
- client/registerCapability: x2 L31..L80
- textDocument/publishDiagnostics: x1 L223..L223

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L21', 'L97'], ends ['L7', 'L30', 'L105'], 12 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L34', 'L83', 'L107'], ends ['L36', 'L85', 'L109'], 0 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L39'], ends ['L57'], 3 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L41', 'L87'], ends ['L79', 'L90'], 32 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L92', 'L115'], ends ['L95', 'L123'], 2 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L118', 'L132'], ends ['L124', 'L218'], 82 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L221'], ends ['L224'], 0 reports

## out: responses
- L2 response to L1 initialize
- L24 response to L18 experimental/runnables: 1 runnables (0 with location) ['cargo check --workspace']
- L214 response to L148 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L228 response to L227 experimental/runnables: 4 runnables (2 with location) ['test-mod a::b::tests', 'test a::b::tests::it_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L230 response to L229 experimental/runnables: 4 runnables (2 with location) ['test-mod a::b::tests', 'test a::b::tests::it_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L239 response to L232 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L241 response to L240 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L250 response to L243 experimental/runnables: 18 runnables (16 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::added', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L252 response to L251 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L15 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L19 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L37 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L219 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}

## failure/absence notes (checked against the lines above)
- The request sent together with the folder add and didOpen (L18), before any load, is answered at once (L24) with one location-less runnable `cargo check --workspace`, `cwd` `${PROJECT}/demo/src` (the file's folder), no `workspaceRoot`, no `environment`: no error, no empty list. Skipping location-less runnables turns it into "nothing".
- During indexing (status ok/not quiescent, L37..L219) the answer (L214 to L148) is complete, 17 runnables; it took 0.9 s (t 2391 → 3268) while cachePriming ran.
- `demo/src/a/b.rs` was never opened: answered from disk, complete (L228), with a position too (L230).
- didChange inserting 3 lines at line 1 (L231) and the request right behind it (L232): the answer (L239) has the new positions (`test-mod a` at 4, it_works at 34): not stale. A second change inserting a test (L242) then the request (L243): the answer (L250) holds `test tests::added` at 34. No ContentModified error in this session.
- Ended with shutdown (L251) and exit (L253), record-lsp exit 0.

---

# contract: runnables-cold-burst  (253 lines; last line L253: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L11 response to server request id=0
- L12 response to server request id=1
- L13 response to server request id=2
- L14 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L17 textDocument/didOpen demo/src/lib.rs v1
- L18 experimental/runnables#2 demo/src/lib.rs
- L23 response to server request id=4
- L29 experimental/runnables#3 demo/src/lib.rs
- L34 response to server request id=5
- L37 response to server request id=6
- L42 response to server request id=7
- L46 response to server request id=8
- L68 experimental/runnables#4 demo/src/lib.rs
- L77 response to server request id=9
- L78 experimental/runnables#5 demo/src/lib.rs
- L83 response to server request id=10
- L88 experimental/runnables#6 demo/src/lib.rs
- L95 response to server request id=11
- L99 response to server request id=12
- L102 experimental/runnables#7 demo/src/lib.rs
- L103 experimental/runnables#8 demo/src/lib.rs
- L104 experimental/runnables#9 demo/src/lib.rs
- L105 experimental/runnables#10 demo/src/lib.rs
- L106 experimental/runnables#11 demo/src/lib.rs
- L107 experimental/runnables#12 demo/src/lib.rs
- L108 experimental/runnables#13 demo/src/lib.rs
- L109 experimental/runnables#14 demo/src/lib.rs
- L110 experimental/runnables#15 demo/src/lib.rs
- L111 experimental/runnables#16 demo/src/lib.rs
- L112 experimental/runnables#17 demo/src/lib.rs
- L113 experimental/runnables#18 demo/src/lib.rs
- L117 response to server request id=13
- L120 response to server request id=14
- L125 response to server request id=15
- L141 experimental/runnables#19 demo/src/lib.rs
- L142 experimental/runnables#20 demo/src/lib.rs
- L143 experimental/runnables#21 demo/src/lib.rs
- L146 response to server request id=16
- L166 response to server request id=17
- L167 response to server request id=18
- L168 response to server request id=19
- L171 response to server request id=20
- L225 experimental/runnables#22 demo/src/lib.rs
- L227 experimental/runnables#23 demo/src/lib.rs
- L233 response to server request id=21
- L250 response to server request id=22
- L251 shutdown#24
- L253 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x5 L4..L230
- window/workDoneProgress/create: x14 L5..L231
- workspace/semanticTokens/refresh: x2 L8..L163
- workspace/inlayHint/refresh: x2 L9..L164
- workspace/diagnostic/refresh: x3 L10..L249
- client/registerCapability: x2 L33..L116
- textDocument/publishDiagnostics: x1 L241..L241

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L21', 'L41', 'L81'], ends ['L7', 'L32', 'L74', 'L92'], 18 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L36', 'L94', 'L119'], ends ['L38', 'L96', 'L121'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L45', 'L123'], ends ['L67', 'L140'], 34 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L76'], ends ['L115'], 3 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L98', 'L147'], ends ['L100', 'L162'], 1 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L170'], ends ['L229'], 52 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L232'], ends ['L248'], 13 reports

## out: responses
- L2 response to L1 initialize
- L24 response to L18 experimental/runnables: 1 runnables (0 with location) ['cargo check --workspace']
- L30 response to L29 experimental/runnables: 1 runnables (0 with location) ['cargo check --workspace']
- L70 response to L68 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L79 response to L78 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L90 response to L88 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L144 response to L102 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L149 response to L105 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L150 response to L103 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L151 response to L107 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L152 response to L141 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L153 response to L142 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L154 response to L113 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L155 response to L108 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L156 response to L111 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L157 response to L106 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L158 response to L104 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L159 response to L110 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L160 response to L109 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L161 response to L112 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L180 response to L143 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L226 response to L225 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L228 response to L227 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L252 response to L251 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L15 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L19 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L39 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L230 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}

## failure/absence notes (checked against the lines above)
- `target/rust-analyzer` deleted before the start (cold build of tokio's proc macros). Requests every 100 ms from the folder add on (L18 onwards), without waiting for answers.
- Before the crate graph (L18, L29): one location-less `cargo check --workspace` each (L24, L30).
- From the first `Building CrateGraph` end (L38, status ok/not quiescent L39) the answers are complete, `test tests::async_works` (tokio) included, before the proc macros were loaded (L70, L79, L90).
- While `Building compile-time-deps` ran (L76..L115) and the reload after it, requests sent from L102 on got no answer until L144; then they came in a burst L144..L161 (L180 for the last) OUT OF ORDER (ids 7, 10, 8, 12, 19, 20, 18, 13, 16, 11, 9, 15, 14, 17), all complete. No error, no ContentModified.
- Ended with shutdown and exit, record-lsp exit 0.

---

# contract: runnables-capability  (232 lines; last line L232: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L8 response to server request id=0
- L12 response to server request id=1
- L13 response to server request id=2
- L14 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L17 textDocument/didOpen demo/src/lib.rs v1
- L22 response to server request id=4
- L30 response to server request id=5
- L33 response to server request id=6
- L39 response to server request id=7
- L43 response to server request id=8
- L79 response to server request id=9
- L82 response to server request id=10
- L87 response to server request id=11
- L92 response to server request id=12
- L97 response to server request id=13
- L106 response to server request id=14
- L111 response to server request id=15
- L112 response to server request id=16
- L113 response to server request id=17
- L119 response to server request id=18
- L120 response to server request id=19
- L127 response to server request id=20
- L128 response to server request id=21
- L129 response to server request id=22
- L132 response to server request id=23
- L219 response to server request id=24
- L223 response to server request id=25
- L224 experimental/runnables#2 demo/src/lib.rs
- L226 experimental/discoverTest#3
- L228 textDocument/codeLens#4
- L230 shutdown#5
- L232 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x5 L4..L216
- window/workDoneProgress/create: x14 L5..L217
- workspace/semanticTokens/refresh: x3 L9..L124
- workspace/inlayHint/refresh: x3 L10..L125
- workspace/diagnostic/refresh: x4 L11..L222
- client/registerCapability: x2 L29..L78
- textDocument/publishDiagnostics: x1 L220..L220

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L20', 'L95'], ends ['L7', 'L28', 'L103'], 12 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L32', 'L81', 'L105'], ends ['L34', 'L83', 'L107'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L37', 'L85'], ends ['L77', 'L88'], 32 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L42'], ends ['L51'], 3 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L90', 'L115'], ends ['L93', 'L121'], 2 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L118', 'L131'], ends ['L123', 'L215'], 83 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L218'], ends ['L221'], 0 reports

## out: responses
- L2 response to L1 initialize
- L225 response to L224 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L227 response to L226 experimental/discoverTest
- L229 response to L228 textDocument/codeLens
- L231 response to L230 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L15 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L18 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L35 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L216 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}

## failure/absence notes (checked against the lines above)
- Thoreau's initialize unchanged (L1: no `experimental.testExplorer`, no `experimental.commands`): `experimental/runnables` answers in full (L225).
- `experimental/discoverTest` answers even without `testExplorer` declared (L227: packages/targets as items, `runnable` null at that level). Not needed for the plan.
- `textDocument/codeLens` answers `[]` (L229): run/debug lenses need `experimental.commands` (rust-analyzer.runSingle), which Thoreau does not declare; runnables don't.
- Ended with shutdown and exit, record-lsp exit 0.

---

# contract: runnables-show-output-option  (259 lines; last line L259: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L9 response to server request id=0
- L12 response to server request id=1
- L13 response to server request id=2
- L14 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L17 textDocument/didOpen demo/src/lib.rs v1
- L18 textDocument/didOpen demo/src/a.rs v1
- L19 textDocument/didOpen demo/src/a/b.rs v1
- L20 textDocument/didOpen demo/src/main.rs v1
- L21 textDocument/didOpen demo/src/bin/tool.rs v1
- L22 textDocument/didOpen demo/tests/api.rs v1
- L23 textDocument/didOpen demo/tests/sub/main.rs v1
- L24 textDocument/didOpen demo/tests/sub/helper.rs v1
- L25 textDocument/didOpen demo/examples/ex.rs v1
- L26 textDocument/didOpen demo/benches/bb.rs v1
- L27 textDocument/didOpen other/src/x/a.rs v1
- L32 response to server request id=4
- L40 response to server request id=5
- L43 response to server request id=6
- L49 response to server request id=7
- L53 response to server request id=8
- L91 response to server request id=9
- L94 response to server request id=10
- L99 response to server request id=11
- L104 response to server request id=12
- L109 response to server request id=13
- L118 response to server request id=14
- L127 response to server request id=15
- L128 response to server request id=16
- L129 response to server request id=17
- L130 response to server request id=18
- L131 response to server request id=19
- L139 response to server request id=20
- L140 response to server request id=21
- L141 response to server request id=22
- L144 response to server request id=23
- L230 response to server request id=24
- L234 response to server request id=25
- L235 experimental/runnables#2 demo/src/lib.rs
- L237 experimental/runnables#3 demo/src/a.rs
- L239 experimental/runnables#4 demo/src/a/b.rs
- L241 experimental/runnables#5 demo/src/main.rs
- L243 experimental/runnables#6 demo/src/bin/tool.rs
- L245 experimental/runnables#7 demo/tests/api.rs
- L247 experimental/runnables#8 demo/tests/sub/main.rs
- L249 experimental/runnables#9 demo/tests/sub/helper.rs
- L251 experimental/runnables#10 demo/examples/ex.rs
- L253 experimental/runnables#11 demo/benches/bb.rs
- L255 experimental/runnables#12 other/src/x/a.rs
- L257 shutdown#13
- L259 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x5 L4..L227
- window/workDoneProgress/create: x14 L5..L228
- workspace/semanticTokens/refresh: x3 L8..L136
- workspace/inlayHint/refresh: x3 L10..L137
- workspace/diagnostic/refresh: x4 L11..L233
- client/registerCapability: x2 L39..L90
- textDocument/publishDiagnostics: x1 L231..L231

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L30', 'L107'], ends ['L7', 'L38', 'L115'], 12 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L42', 'L93', 'L117'], ends ['L44', 'L95', 'L119'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L47', 'L97'], ends ['L89', 'L100'], 34 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L52'], ends ['L63'], 3 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L102', 'L124'], ends ['L105', 'L133'], 2 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L132', 'L143'], ends ['L135', 'L226'], 82 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L229'], ends ['L232'], 0 reports

## out: responses
- L2 response to L1 initialize
- L236 response to L235 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L238 response to L237 experimental/runnables: 6 runnables (4 with location) ['test-mod a', 'test a::a_direct', 'test-mod a::tests', 'test a::tests::a_inner', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L240 response to L239 experimental/runnables: 4 runnables (2 with location) ['test-mod a::b::tests', 'test a::b::tests::it_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L242 response to L241 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L244 response to L243 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run tool', 'test tool_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L246 response to L245 experimental/runnables: 6 runnables (4 with location) ['test-mod ', 'test api_works', 'test-mod nested', 'test nested::api_nested', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L248 response to L247 experimental/runnables: 5 runnables (3 with location) ['test-mod ', 'test-mod helper', 'test sub_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L250 response to L249 experimental/runnables: 4 runnables (2 with location) ['test-mod helper', 'test helper::helper_test', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L252 response to L251 experimental/runnables: 3 runnables (1 with location) ['run ex', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L254 response to L253 experimental/runnables: 3 runnables (1 with location) ['bench bench_add', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L256 response to L255 experimental/runnables: 4 runnables (2 with location) ['test-mod x::a::b::tests', 'test x::a::b::tests::it_works', 'cargo check -p other --all-targets', 'cargo test -p other --all-targets']
- L258 response to L257 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L15 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L28 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L45 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L227 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}

## failure/absence notes (checked against the lines above)
- A VARIANT, not Thoreau's initialize: options plus `"runnables": {"extraTestBinaryArgs": ["--show-output"]}` in initializationOptions (L1) and in every workspace/configuration answer.
- Every `--nocapture` of runnables-files is replaced by `--show-output` at the same place (`[<path>, "--exact", "--show-output", "--include-ignored"]`, modules `[<path>, "--show-output"]`) (L236); nothing else changes.
- Ended with shutdown and exit, record-lsp exit 0.

---

# contract: runnables-nightly-bench  (274 lines; last line L274: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L11 response to server request id=0
- L12 response to server request id=1
- L13 response to server request id=2
- L14 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L17 textDocument/didOpen demo/benches/bb.rs v1
- L18 textDocument/didOpen demo/src/lib.rs v1
- L23 response to server request id=4
- L31 response to server request id=5
- L34 response to server request id=6
- L43 response to server request id=7
- L44 response to server request id=8
- L88 response to server request id=9
- L93 response to server request id=10
- L103 response to server request id=11
- L107 response to server request id=12
- L112 response to server request id=13
- L115 response to server request id=14
- L120 response to server request id=15
- L125 response to server request id=16
- L160 response to server request id=17
- L161 response to server request id=18
- L162 response to server request id=19
- L165 response to server request id=20
- L250 response to server request id=21
- L267 response to server request id=22
- L268 experimental/runnables#2 demo/benches/bb.rs
- L270 experimental/runnables#3 demo/src/lib.rs
- L272 shutdown#4
- L274 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x5 L4..L247
- window/workDoneProgress/create: x14 L5..L248
- workspace/semanticTokens/refresh: x2 L8..L157
- workspace/inlayHint/refresh: x2 L9..L158
- workspace/diagnostic/refresh: x3 L10..L266
- client/registerCapability: x2 L30..L111

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L21', 'L38', 'L91'], ends ['L7', 'L29', 'L85', 'L100'], 18 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L33', 'L102', 'L114'], ends ['L35', 'L104', 'L116'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L41', 'L118'], ends ['L80', 'L156'], 66 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L87'], ends ['L110'], 3 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L106', 'L123'], ends ['L108', 'L126'], 1 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L164'], ends ['L246'], 80 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L249'], ends ['L265'], 14 reports

## out: responses
- L2 response to L1 initialize
- L269 response to L268 experimental/runnables: 3 runnables (1 with location) ['bench bench_add', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L271 response to L270 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L273 response to L272 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L15 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L19 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L36 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L247 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}

## failure/absence notes (checked against the lines above)
- rust-analyzer started with `RUSTUP_TOOLCHAIN=nightly` (1.103.0-nightly 2026-12-18, minimal profile: no rust-src). Status ok/quiescent all the same.
- benches/bb.rs: `bench bench_add`, cargoArgs `bench --package demo --bench bb`, executableArgs `["bench_add", "--exact", "--nocapture"]`, range 3:0-6:1, selection 4:3-4:12 (L269): identical to stable (runnables-files L273); `environment.RUSTC_TOOLCHAIN` names the nightly toolchain.
- lib.rs: the same 17 runnables as on stable (L271).
- Ended with shutdown and exit, record-lsp exit 0.

---


# contract: runnables-startup  (248 lines; last line L248: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L4 experimental/runnables#2 demo/src/lib.rs
- L5 workspace/didChangeWorkspaceFolders
- L6 textDocument/didOpen demo/src/lib.rs v1
- L15 response to server request id=0
- L16 response to server request id=1
- L17 response to server request id=2
- L18 response to server request id=3
- L25 response to server request id=4
- L34 response to server request id=5
- L37 response to server request id=6
- L44 response to server request id=7
- L46 response to server request id=8
- L95 response to server request id=9
- L98 response to server request id=10
- L103 response to server request id=11
- L108 response to server request id=12
- L127 response to server request id=13
- L136 response to server request id=14
- L142 response to server request id=15
- L143 response to server request id=16
- L144 response to server request id=17
- L145 response to server request id=18
- L150 response to server request id=19
- L156 response to server request id=20
- L157 response to server request id=21
- L158 response to server request id=22
- L161 response to server request id=23
- L206 experimental/runnables#3 demo/src/lib.rs
- L246 shutdown#4
- L248 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x6 L7..L245
- window/workDoneProgress/create: x13 L9..L159
- workspace/semanticTokens/refresh: x3 L12..L153
- workspace/inlayHint/refresh: x3 L13..L154
- workspace/diagnostic/refresh: x3 L14..L155
- client/registerCapability: x2 L33..L94

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L10', 'L23', 'L125'], ends ['L11', 'L32', 'L133'], 13 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L36', 'L97', 'L135'], ends ['L38', 'L99', 'L137'], 0 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L41'], ends ['L83'], 3 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L43', 'L101'], ends ['L93', 'L123'], 58 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L106', 'L146'], ends ['L113', 'L151'], 2 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L149', 'L160'], ends ['L152', 'L244'], 80 reports

## out: responses
- L2 response to L1 initialize
- L21 response to L4 experimental/runnables ERROR {"code": -32603, "message": "file not found: ${PROJECT}/demo/src/lib.rs"}
- L240 response to L206 experimental/runnables: 17 runnables (15 with location) ['test-mod ', 'test-mod a', 'doctest add_one', 'doctest Thing::double', 'test-mod tests', 'test tests::it_works', 'test tests::fails', 'test tests::ignored_slow', 'test tests::ignored_plain', 'test tests::panics', 'test tests::panics_wrong', 'test tests::prints', 'test tests::prints_and_fails', 'test tests::thread_panics', 'test tests::async_works', 'cargo check -p demo --all-targets', 'cargo test -p demo --all-targets']
- L247 response to L246 shutdown

## notable messages
- L7 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L8 serverStatus {'health': 'warning', 'quiescent': False, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L19 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L20 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L39 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L245 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}
## failure/absence notes (checked against the lines above)
- Thoreau's order when a file is open as the server starts: the runnables request (L4) goes out before the folder add
  (L5) and the file's didOpen (L6), as the session tells its state listeners Running before it opens the documents on
  the new server again. rust-analyzer answers it with an error (L21, code -32603, "file not found"): unlike an unopened
  file after the load (runnables-early L228), a file it neither loaded nor was sent is unknown to it.
- Asked again 1 s later (L206, after the didOpen, the workspace warm from earlier sessions): complete, 17 runnables
  (L240), 0.2 s after the request.
- Ended with shutdown (L246) and exit (L248), record-lsp exit 0.

---


# contract: runnables-opened  (276 lines; last line L276: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L12 response to server request id=0
- L13 response to server request id=1
- L14 response to server request id=2
- L15 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L17 textDocument/didOpen demo/src/main.rs v1
- L18 experimental/runnables#2 demo/src/main.rs
- L23 response to server request id=4
- L32 response to server request id=5
- L35 response to server request id=6
- L41 response to server request id=7
- L52 response to server request id=8
- L105 response to server request id=9
- L113 response to server request id=10
- L114 response to server request id=11
- L119 response to server request id=12
- L124 response to server request id=13
- L150 experimental/runnables#3 demo/src/main.rs
- L154 response to server request id=14
- L163 response to server request id=15
- L166 response to server request id=16
- L169 response to server request id=17
- L170 response to server request id=18
- L174 response to server request id=19
- L179 response to server request id=20
- L185 response to server request id=21
- L186 response to server request id=22
- L187 response to server request id=23
- L190 response to server request id=24
- L195 experimental/runnables#4 demo/src/main.rs
- L257 response to server request id=25
- L261 response to server request id=26
- L262 experimental/runnables#5 demo/src/main.rs
- L264 experimental/runnables#6 demo/src/main.rs
- L266 experimental/runnables#7 demo/src/main.rs
- L268 experimental/runnables#8 demo/src/main.rs
- L270 experimental/runnables#9 demo/src/main.rs
- L272 experimental/runnables#10 demo/src/main.rs
- L274 shutdown#11
- L276 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x5 L4..L254
- window/workDoneProgress/create: x15 L5..L255
- workspace/semanticTokens/refresh: x3 L8..L182
- workspace/inlayHint/refresh: x3 L9..L183
- workspace/diagnostic/refresh: x4 L10..L260
- client/registerCapability: x2 L31..L110
- textDocument/publishDiagnostics: x1 L258..L258

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L21', 'L44', 'L152'], ends ['L7', 'L30', 'L102', 'L160'], 18 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L34', 'L112', 'L162'], ends ['L36', 'L115', 'L164'], 0 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L39', 'L117'], ends ['L100', 'L149'], 76 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L104'], ends ['L109'], 3 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L122', 'L172'], ends ['L125', 'L175'], 2 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L178', 'L189'], ends ['L181', 'L253'], 61 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L256'], ends ['L259'], 0 reports

## out: responses
- L2 response to L1 initialize
- L24 response to L18 experimental/runnables: 1 runnables (0 with location) ['cargo check --workspace']
- L176 response to L150 experimental/runnables ERROR {"code": -32801, "message": "content modified"}
- L248 response to L195 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L263 response to L262 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L265 response to L264 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L267 response to L266 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L269 response to L268 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L271 response to L270 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L273 response to L272 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L275 response to L274 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L11 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L19 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L37 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L254 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}
## failure/absence notes (checked against the lines above)
- A file opened 2 s after `initialized`, the folder added with it (L16, L17), as Thoreau's roots-only mode sends them
  for the first file of a root (rust-editor's roots-only-status L16, L17), the workspace warm. The request right behind
  the didOpen (L18) is answered before the load (L24): one `cargo check --workspace` with no `workspaceRoot`, as in
  runnables-early L24. The next one (L150), sent while the crate graph is built, gets an error (L176, code -32801,
  "content modified"). The one after (L195) is complete (L248), before the quiescent status (L254); so are those after
  it (L263..L273). No empty answer (`[]`) came at any point.
- Ended with shutdown (L274) and exit (L276), record-lsp exit 0.

---


# contract: runnables-reload  (425 lines; last line L425: dir=in exit)

## in (client to server), in order
- L1 initialize#1
- L3 initialized
- L11 response to server request id=0
- L12 response to server request id=1
- L13 response to server request id=2
- L14 response to server request id=3
- L16 workspace/didChangeWorkspaceFolders
- L21 response to server request id=4
- L29 response to server request id=5
- L32 response to server request id=6
- L40 response to server request id=7
- L41 response to server request id=8
- L78 response to server request id=9
- L81 response to server request id=10
- L86 response to server request id=11
- L91 response to server request id=12
- L96 response to server request id=13
- L105 response to server request id=14
- L111 response to server request id=15
- L112 response to server request id=16
- L113 response to server request id=17
- L115 response to server request id=18
- L119 response to server request id=19
- L125 response to server request id=20
- L126 response to server request id=21
- L127 response to server request id=22
- L130 response to server request id=23
- L216 response to server request id=24
- L220 response to server request id=25
- L221 textDocument/didOpen demo/src/main.rs v1
- L222 experimental/runnables#2 demo/src/main.rs
- L224 workspace/didChangeWatchedFiles
- L225 experimental/runnables#3 demo/src/main.rs
- L231 response to server request id=26
- L236 experimental/runnables#4 demo/src/main.rs
- L244 response to server request id=27
- L246 response to server request id=28
- L247 response to server request id=29
- L251 response to server request id=30
- L252 response to server request id=31
- L287 response to server request id=32
- L289 response to server request id=33
- L294 response to server request id=34
- L299 response to server request id=35
- L305 response to server request id=36
- L306 response to server request id=37
- L338 response to server request id=38
- L339 response to server request id=39
- L340 response to server request id=40
- L343 response to server request id=41
- L390 response to server request id=42
- L394 response to server request id=43
- L395 experimental/runnables#5 demo/src/main.rs
- L397 experimental/runnables#6 demo/src/main.rs
- L399 experimental/runnables#7 demo/src/main.rs
- L401 experimental/runnables#8 demo/src/main.rs
- L403 experimental/runnables#9 demo/src/main.rs
- L405 experimental/runnables#10 demo/src/main.rs
- L407 experimental/runnables#11 demo/src/main.rs
- L409 experimental/runnables#12 demo/src/main.rs
- L411 experimental/runnables#13 demo/src/main.rs
- L413 experimental/runnables#14 demo/src/main.rs
- L415 experimental/runnables#15 demo/src/main.rs
- L417 experimental/runnables#16 demo/src/main.rs
- L419 experimental/runnables#17 demo/src/main.rs
- L421 experimental/runnables#18 demo/src/main.rs
- L423 shutdown#19
- L425 exit

## out: notifications and server requests (count, first..last line)
- experimental/serverStatus: x7 L4..L387
- window/workDoneProgress/create: x23 L5..L388
- workspace/semanticTokens/refresh: x5 L8..L335
- workspace/inlayHint/refresh: x5 L9..L336
- workspace/diagnostic/refresh: x8 L10..L393
- client/registerCapability: x3 L28..L285
- textDocument/publishDiagnostics: x3 L217..L391

## out: progress tokens (title, begin line, end line, reports)
- rustAnalyzer/Fetching 'Fetching': begins ['L6', 'L19', 'L94', 'L229'], ends ['L7', 'L27', 'L102', 'L239'], 18 reports
- rustAnalyzer/Building CrateGraph 'Building CrateGraph': begins ['L31', 'L80', 'L104', 'L288'], ends ['L33', 'L82', 'L106', 'L290'], 0 reports
- rustAnalyzer/Building compile-time-deps 'Building compile-time-deps': begins ['L36', 'L248'], ends ['L52', 'L284'], 6 reports
- rustAnalyzer/Roots Scanned 'Roots Scanned': begins ['L38', 'L84', 'L292'], ends ['L76', 'L87', 'L334'], 61 reports
- rustAnalyzer/Loading proc-macros 'Loading proc-macros': begins ['L89', 'L114', 'L297'], ends ['L92', 'L120', 'L300'], 3 reports
- rustAnalyzer/cachePriming 'Indexing': begins ['L118', 'L129', 'L250', 'L342'], ends ['L121', 'L212', 'L280', 'L386'], 150 reports
- rust-analyzer/flycheck/0 'cargo check': begins ['L215', 'L302', 'L389'], ends ['L218', 'L303', 'L392'], 0 reports

## out: responses
- L2 response to L1 initialize
- L223 response to L222 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L227 response to L225 experimental/runnables ERROR {"code": -32801, "message": "content modified"}
- L237 response to L236 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run demo', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L396 response to L395 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L398 response to L397 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L400 response to L399 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L402 response to L401 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L404 response to L403 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L406 response to L405 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L408 response to L407 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L410 response to L409 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L412 response to L411 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L414 response to L413 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L416 response to L415 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L418 response to L417 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L420 response to L419 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L422 response to L421 experimental/runnables: 6 runnables (3 with location) ['test-mod ', 'run renamed', 'test main_test', 'cargo check -p demo --all-targets', 'cargo run -p demo', 'cargo test -p demo --all-targets']
- L424 response to L423 shutdown

## notable messages
- L4 serverStatus {'health': 'warning', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.'}
- L15 serverStatus {'health': 'error', 'quiescent': True, 'message': 'Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the [`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting.\n\nFailed to load workspaces.'}
- L17 serverStatus {'health': 'error', 'quiescent': False, 'message': 'Failed to load workspaces.'}
- L34 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L213 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}
- L226 serverStatus {'health': 'ok', 'quiescent': False, 'message': None}
- L387 serverStatus {'health': 'ok', 'quiescent': True, 'message': None}
## failure/absence notes (checked against the lines above)
- main.rs opened after the load and its flycheck ended (L213 quiescent; 15 s later L221), answered complete (L223,
  `run demo`). Then demo's Cargo.toml was rewritten on disk to name the binary of `src/main.rs` `renamed` and
  `workspace/didChangeWatchedFiles` sent for it (L224); runnables asked every 30 ms until 1 s after the reload's
  quiescent status. The request right behind the change (L225) gets "content modified" (L227, -32801). While reloading
  (L226 not quiescent, the Fetching at L229..L239), L236 is answered complete but for the old Cargo.toml (L237,
  `run demo`, with `workspaceRoot`): nothing in it tells it from a current answer. After the quiescent status (L387)
  every answer has the new name (L396..L422, `run renamed`).
- In other tries of the same scenario the answer while reloading already had the new name; which one comes depends on
  when the request reaches the reload. Cargo.toml was restored after the session.
- Ended with shutdown (L423) and exit (L425), record-lsp exit 0.

---
