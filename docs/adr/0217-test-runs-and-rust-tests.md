# 0217. Test runs and Rust tests

- Status: accepted; see [0087](0087-commands-in-an-interactive-login-shell.md),
  [0088](0088-shared-command-runs.md), [0061](0061-background-tasks.md), [0215](0215-rust-via-rust-analyzer.md),
  [0216](0216-cargo-view-and-crate-version-hints.md), [0084](0084-testability-logic-out-of-controls.md),
  [0202](0202-resource-monitor.md); amended by [0218](0218-python-tests-through-pytest.md) (results from a report file,
  started and crashed tests, durations, tree paths, a failed build's headline)
- Date: 2026-12-20

## Context
Rust tests ran only per package or target from the Cargo view ([ADR 0216](0216-cargo-view-and-crate-version-hints.md)),
as raw cargo output in its run pane. Nothing ran a single test, the tests of a file or of a folder, and Thoreau had no
test-result UI for any language. The command runs of `command-runs` ([ADR 0088](0088-shared-command-runs.md)) show a
terminal; results need the output read line by line, which a terminal does not give.

## Decision
**The Tests tab.** One generic Tests tab per window (label "Tests"), reused by every test run, room for other languages
later. It opens as an editor tab on the other side of the editor area from the source the run came from (the right side
when the run came from the explorer or the source is on the left); a Tests tab already open stays where the user put it
and is selected there. A run never takes the focus. A toolbar (Rerun, Rerun Failed with the exact names of the last
run's failed tests, Stop, a Hide Passed toggle, a status text) above a results tree (run › suite › modules › tests,
failed ones expanded) beside the output (the selected test's own output; the whole log for the run or a suite;
`path:line:col` links). Closing the tab discards the results and asks first while a run goes (Cancel default). No menu
entry reopens it, nothing is persisted.

**The view** (package `dev.sluide.testruns.ui`; feature page [tests.md](../features/tests.md)):
- `TestRuns.createTab()` gives the window's Tests tab: the open one, or a new one once it was closed. The window opens it
  from `openTab` with `EditorArea.openOnSide(tab, right)`, new public API of `editor-area`: a tab not yet open goes to
  the end of that side (opening the right side as a drop on its half does; the only side without left tabs), an open
  one is selected where it is. Neither moves the focus or changes the current side (`EditorTabs.openOn` and `show`
  leave `current` alone); the tab has no `focusOnShow`. `EditorArea.isOnRight(path)` tells the window which side a
  file's tab is on, so it can map it to `SourceSide`. When the Tests tab sits on the side whose editor has the focus,
  selecting it there takes that editor out of the scene, and with it the focus.
- `TestRuns.showNotice(text, actions, fromSide)` opens the tab and shows a bar above the results with the text and a
  button per `TestRunAction`; the next run that starts, the next notice and `clear()` replace it, a running run goes on.
- **Observation.** The view follows `TestRuns.state` and builds a new tree for each state; within a run it adds tree
  items from the list changes of `suites` and every node's `children` (additions only, at their index: modules are
  inserted before tests) and updates cells from the nodes' `status` and `detail`, never rebuilding. Every subscription
  to a state is dropped when the next state is shown and when the tab closes, so a stopped run that ends after the next
  one started changes nothing on screen. The selected test's `output` property is shown as a whole on each change; the
  run row, a suite or a module shows the `log`, whose changes (lines added at the end, dropped at the start) become
  edits of the shown text (`lineInsertion`, `lineRemoval`). Links are resolved through the shown state's
  `request.resolveLink`, once per path and run; navigation through its `request.navigate`.
- **Output control: a read-only RichTextFX `StyleClassedTextArea`**, as editor-core and the JShell transcript use, one
  paragraph per line. It is virtualized (the log keeps up to 50 000 lines), selects across lines, copies with Shortcut+C
  as every RichTextFX area does, and styles link spans (`tests-link`, underlined) whose hits it can map to a line and
  column. Rejected: a `ListView` of lines, which selects whole lines only and needs its own copy; a `TextArea`, which is
  not virtualized and cannot style a range. The log follows its end while it is scrolled there; a scroll up by the user
  (wheel, Up, Page Up, Home) or a press on the scroll bar stops that at once, so that lines coming before the scroll is
  laid out do not take the view back, and any scroll, key or mouse release starts it again if it shows the end once
  laid out (a drag selection's auto-scroll reaches the end without a scroll event). Lines go into the area's content, not through the area's edits, which move the caret to the edit and
  drop the selection (a key's follow-the-caret then scrolled to the end). The log shown already is not inserted again
  when the run row or a suite is selected. A link's line is 1-based as printed and goes to
  `openFile` as is (its contract is 1-based); the column is not used.
- **Rules out of the controls** (ADR 0084), unit-tested: the status text (`statusText`), Hide Passed
  (`shownWhilePassedHidden`: a test unless it passed, a suite or module while a child shows or it failed or crashed
  itself, so a crashed suite whose tests passed still shows), expansion (`expandsOn`: a node that fails or crashes opens
  with the rows above it; `suiteExpanded`: the only suite, one of several only when it holds a failure, as a suite shows
  running until it ends), link detection (`outputLinks`: a path whose file name has an extension starting with a letter,
  not after a colon or inside a longer path, then `:line[:column]`; times like `12:30` and URLs are no links) and the
  icons and styles of the statuses.
- **Closing.** The tab's `closeWarning` is `TestRuns.closeWarning()`, so the editor area asks as for an editor tab
  (Cancel keeps the tab and the run). Its `dispose` stops the run first and then clears: the stopped run ends into the
  state it forgets, and the cleared, idle state is what a new tab would show.

**The engine** (module `test-runs`, editor family, domain; package `dev.sluide.testruns`):
- `TestRuns`, a window bean: one run at a time. `run(request, fromSide)` asks about unsaved files under the request's
  `unsavedRoot` ("main.rs has unsaved changes." with "Save and Test", "Test Saved Version", Cancel / "3 files in demo
  have unsaved changes." with "Save and Test", "Test Saved Versions", Cancel; Cancel the default, the verb from the
  request; a failed save runs nothing), then, while another run goes, "<running> is still running. Stop it and run
  <next>?" ("Stop and Run", Cancel the default and focused, as the command runs ask); a run being stopped already (Stop,
  the closed Tests tab) is not asked about, the next starts while it ends. The unsaved question comes before
  the stop question, unlike a script's run (ADR 0089), which stops first because the running shell still reads the
  script a save would change: a test run runs built binaries, so saving while it goes changes nothing it runs, and
  cancelling the unsaved question leaves the running run alone. Then it calls `openTab(fromSide)` and starts. The
  questions are function properties tests replace (ADR 0084); their defaults are alerts owned by `dialogOwner()`
  (`unsavedAlert`, `stopAlert`) whose results pure functions read (`unsavedAnswer`, `stopAnswer`; a dismissed dialog
  cancels). The window sets `unsavedUnder`, `save`, `openTab`, `openFile` and `dialogOwner`. `rerun()` runs the last
  request again with a new parser; `rerunFailed()` runs `request.rerunFailed(failedTests)`, enabled only while the shown
  run has failed tests and the request can. `clear()` (the tab closed) forgets the results and the last request without
  stopping anything; closing the window stops the run. `closeWarning()` is "Tests are still running." while one goes.
- A language module builds a `TestRunRequest` (label, folder, command line, extra environment, unsaved root, a parser
  factory, rerun-failed, navigation, link resolution, verb) and a `TestOutputParser` that turns output lines into
  `TestEvent`s: `SuiteStarted(suite, label)`, `TestFinished(id, status, detail)`, `TestOutput(id, text)` (before or
  after the result), `SuiteFinished(suite, crashed)`, `BuildFailed(message)`; since ADR 0218 also
  `TestStarted(id)`, a tree path and a duration of a test, a headline of a failed build, and events read from a report
  file. `SourceSide` (`LEFT`, `RIGHT`: where a run
  came from) is test-runs API; the editor area has no such type, and `ide` maps its sides to it.
- **Process.** The command runs as `$SHELL -l -i -c '<command line>'` (`loginShellRunning`, as every command, [ADR
  0087](0087-commands-in-an-interactive-login-shell.md)) in a pseudo terminal of its own (pty4j, as `loginShellFinds`
  runs the shell): the shell leads a new session and never touches the terminal Thoreau was started from. Not a pipe,
  which the first version used and which was measured: an interactive bash through a pipe opens `/dev/tty` when Thoreau
  has a controlling terminal (started from a terminal) and takes that terminal's foreground for the run, and it prints
  two job-control lines first. The terminal has `TERM=xterm-256color` and 1000 columns by 50 rows, wide so that nothing
  is cut or wrapped; the shell starts in the request's folder (checked first: pty4j starts it elsewhere when the folder
  is missing) with Thoreau's environment plus the request's (the Rust side adds `CARGO_TERM_COLOR=never`). stderr is the
  same terminal, in order with stdout. Closing stdin would close the whole terminal, so one end of file (Ctrl-D) is
  typed instead: the first read of stdin ends, a second one waits until the run is stopped. On macOS a new terminal has
  ECHO on (the BSD default; pty4j does not change it), so the terminal echoes it as `^D\b\b` before the output (read
  from the 4.4BSD/XNU tty code, not measured); on Linux nothing is echoed (measured). No job-control lines appear in a
  terminal (measured with bash 5.2 and zsh 5.9), so none are filtered; a command line that puts something in the
  background makes the shell print job notices (`[1] <pid>`), which stay in the log.
- **Lines.** The output is read on a platform thread (pty4j reads in a native call, which would pin a virtual thread's
  carrier for the whole run), decoded as UTF-8 and cut into lines at `\n`, lines over 64 Ki characters cut. A `\r` is
  dropped; one that no `\n` follows starts the line over, as in a terminal, so a progress bar keeps its last frame
  (measured with cargo 1.100: frames padded to the terminal's width, joined by `\r`, then `\r    Finished …`). A
  backspace moves back one character and what follows overwrites, as in a terminal, so the echoed `^D\b\b` leaves
  nothing in the first line. Escape sequences are dropped before the log and the parser: control sequences (`ESC [ …
  final byte`: colours, cursor moves, erasing), operating system commands ended by BEL or ST (`ESC ] …`: titles, links)
  and character set designations (`ESC ( B`). libtest colours its results in a terminal whatever `CARGO_TERM_COLOR` says
  (measured: `test x ... \e[31mFAILED\e(B\e[m`, the reset from terminfo), and the engine is generic.
- **Batches.** Lines reach the JavaFX thread in batches: a line read while a batch is posted joins it, so a run that
  prints thousands of lines quickly posts few steps. The parser and the state get a batch at once. The parser's
  `ended(exitCode)` comes after the last batch, once the process ended and its output was read to the end (and then its
  report file, ADR 0218). pty4j ends
  the read as soon as the shell ended (measured: within milliseconds, also while a process the shell left in the
  background still holds the terminal; what that process prints later is lost); the end waits for the read at most 2 s
  all the same.
- **Stop.** `stop()` lists the shell's descendants first (once the shell is gone they are no longer its descendants;
  destroying only the shell orphans cargo), sends SIGTERM to the shell and to them, and after 2 s kills them, the
  shell's descendants of that moment and the shell. Every signal goes through a `ProcessHandle`, which checks the
  process's start time, never through pty4j's `destroy` by a bare process id, which another process may have once the
  shell ended; a shell that was not found when the run started had ended and gets none. An interactive shell in a
  terminal ignores SIGTERM (measured with bash and zsh): it lives on while its children end, so what they print while
  they end still comes (measured: a child's TERM trap that prints after 0.3 s and after 1 s; through the pipe that line
  was lost, since the JDK closes the output of an ended process unless a read is blocked in it), and once they ended it
  goes on with the rest of the command line until the kill. Killing the shell at once was measured too and not taken:
  the kernel then hangs up the terminal's foreground job, which ends cargo without its TERM handling and loses what it
  prints. The background task row "Tests: <label>" stops the run too (✕); the Resource Monitor names the shell "Tests"
  (`ChildProcessLabels`, never the arguments).
- **Status** is Thoreau's: Stopped when Thoreau stopped the run, whatever the exit code (measured after a stop: 143,
  141, 0); Build failed (or the event's headline, ADR 0218) after a `BuildFailed` event; Failed when a test failed or
  crashed or a suite crashed, also with exit code
  0, or with another exit code than 0; Passed otherwise; Could not start with the reason when the shell did not start
  (for any error: also when pty4j's native library cannot load).
- **State.** `TestRuns.state` holds a `TestRunState` per run (a fresh one for every run and after `clear()`; an idle one
  before the first): its `request` (`null` in the idle one; the view navigates and resolves links through the request of
  the state it shows, so they always belong to the run on screen, also after a stop for the next run), label, status,
  counts (passed, failed, ignored), the time (`elapsed()`, `total`), the suites as `TestNode`s and the whole log. Suites
  are keyed by their key and labelled with the parser's label; test names are split at `::` into module nodes (a module
  and a test may share a name), modules before tests at each level, each in the order reported; a name with a space or
  an empty part stays whole (doc tests: `demo/src/lib.rs - Foo::bar (line 6)`). A module's status adds up its tests
  (failed, else running, else stopped, else passed, else ignored; running, stopped and crashed tests exist only for
  tools that report a test's start, ADR 0218); a suite runs until its `SuiteFinished`, then adds up or shows crashed;
  a suite
  still running at the end is stopped when the run was. A test reported twice keeps its node with the last result. A
  test's output is its `TestOutput` texts joined with line breaks. The log keeps the last 50 000 lines and 2 Mi
  characters; once it drops lines its first line says so.
- **Observation.** The view observes in place, on the JavaFX thread: `state` changes per run (rebuild the tree then);
  within a run, `suites` and every node's `children` are observable lists that only grow, a node's `status`, `detail`
  and `output` are properties, the counts are properties, and the `log` grows at its end and loses lines at its start. A
  view adds tree items from list changes and updates cells from the properties, never rebuilding on a line. Outputs and
  counts change once per batch.

**Rust** (module `rust-tests`):
- **Plain libtest output.** Results are parsed from libtest's plain output on the stable toolchain, not from `-Z
  unstable-options --format json` (nightly or `RUSTC_BOOTSTRAP` only). Consequence: no per-test durations, only the
  run's total. Every test run adds `--no-fail-fast` (else cargo stops after the first failing binary) and, after `--`,
  `--show-output` (the output of passing tests is kept). rust-analyzer's runnables carry `--nocapture`, which Thoreau
  replaces with `--show-output`: with `--nocapture` parallel tests' prints interleave with the result lines (measured,
  `many-parallel-nocapture.txt`). A suite's key carries the package (two packages both print `Running unittests
  src/lib.rs`), taken from the executable path; its label is cargo's text (`unittests src/lib.rs`, `tests/api.rs`,
  `Doc-tests demo`), prefixed with the package when the run spans packages. A binary that ends without `test result:`
  (`process::exit`, abort) is a crashed suite; a compile error before any `Running` line is a failed build.
- **Runnables.** The gutter ▶ and the editor context menu come from rust-analyzer's `experimental/runnables` for the
  open document, once rust-analyzer serves the file: "Run Test it_works", "Run Tests in Module tests", "Run Doc Test
  Foo::bar", "Run Benchmark name", and "Run name" for a `fn main` (in a terminal tab "Run <bin>", no tree). ▶ sits on
  `targetSelectionRange.start.line`; the menu offers the innermost runnable by `targetRange` lines. The spike's
  rewrites: `--nocapture` becomes `--show-output`; single tests keep `--exact --include-ignored`; a non-empty module
  filter gets `::` appended (rust-analyzer's `test-mod a` filters on `a`); whole-file runnables get no ▶ and no menu
  item ("Run Tests in File" covers them); runnables without a location are skipped.
- **Path mapping** of files and folders, from `cargo metadata`'s targets (not rust-analyzer), for the explorer's and the
  menu's "Run Tests": the workspace root → `--workspace`; a package root → `-p pkg`; a folder of member packages → `-p a
  -p b`; a target's root file → that target (`--lib`, `--bin x`, `--test api`, …); `src/` → `--lib --bins`; `src/bin/` →
  `--bins`; `tests/` → `--test '*'`; a module file or folder below a target's root folder → that target with the filter
  `a::b::`. Limits: libtest filters match substrings, so `a::b::` also matches `x::a::b::…`; `#[path]` modules are
  mapped by their location only. Panic and compile-error paths are relative to the workspace root, where runs start;
  navigation maps a test back by the longest module path that has a file, then a scan for `fn <name>`.
- **Parser rules** (`LibtestParser`, fixtures of the spike in `modules/rust-tests/src/test/resources/libtest/`). A suite's
  key is `<package>/<cargo's text>` (`demo/unittests src/lib.rs`); the package is read from the executable path
  (`build/<package>/<hash>/out/` with cargo 1.100, `deps/<crate>-<hash>` before it, the crate mapped to its package
  through the workspace's target names) and `Doc-tests <crate>` takes the package of its crate name. A test line is
  split at its last ` ... ` and ends in `ok`, `FAILED`, `ignored[, reason]` or `bench: …`; ` - should panic` is dropped
  from the name. The `---- name stdout ----` blocks under `successes:` and `failures:` are the tests' output (blank lines
  around a block are dropped); inside a block nothing is a result line, and the name lists after a bare `successes:` or
  `failures:` give no events. Names are trimmed at the end (libtest pads benchmark names) and lose ` - compile`, ` - compile fail` and ` - should
  panic`. Suite starts (`Running …`, `Doc-tests …`) need cargo's status column (three or more leading spaces) and are
  not looked for while a block is open (libtest prints the blocks after the last test, so a captured `Running x (y)`
  is output); a block ends at the next header, at a `successes:` or `failures:` line after a blank line, or at
  `test result: ok|FAILED. N passed;`, and keeps at most 2 Mi characters (a marker line says it was cut). A suite with no
  `test result:` when the next suite starts or the output ends is crashed.
  Before any suite, `error: could not compile …` is the build failure (cargo's own line, once); any other first `error`
  line is one only if the process then exits non-zero with no suite started.
- **Requests.** The label is the command as typed without `--no-fail-fast` and `--show-output` (`cargo test -p demo
  --lib -- a::`); the process runs in the workspace root. An empty module filter (the crate root's) is dropped. Rerun
  failed runs the same selection with the failed names, `--exact` and, if the original had it, `--include-ignored`
  (a test started with ▶ that was ignored); the failed names are as libtest printed them. Links in the output resolve
  against the workspace root, then the package roots, and only to existing files inside the workspace.
- **Path mapping details** (`RustTestScopes`). `src/` runs the lib and the bins that exist, `tests/` runs `--test '*'`
  when the package has integration tests, `examples/` and `benches/` run `--examples` and `--benches`; a folder that
  is the root folder of a target (`tests/sub/`, `src/bin/multi/`) runs that target. A module below a root folder takes
  the deepest root folder, the library before a binary; the files of `tests/`, `examples/`, `benches/` and `src/bin/`
  own no modules (cargo makes each a target), and a library at the package root owns none. Paths that no target holds
  (`target/`, `build.rs`, `README.md`) run nothing: "No tests here." Required features of a single target come along
  as `--features`.
- **Launch.** `RustTests` finds the workspace root with `CargoRoots` on its own executor, asks `CargoSession` for its
  state, loads when it is not loaded or stale (once) and waits on the session's notifications, subscribing only for the
  wait. A root that an earlier load found untrusted is not loaded again here: the session resets it to not loaded when
  the project trust turns to allow cargo (ADR 0216), so a launch after trusting loads it, and a refusal of that load is
  the problem. The answer is a launch: the run, a terminal command (`cargo run`, for a binary, without waiting for the load),
  or a problem whose text and actions are the session's states (untrusted: Review…; no cargo: Install Rust…, Retry;
  failed: Retry, which loads again; the load was stopped: Retry, which loads again; outside the trust check's coverage: none). `appliesTo` is the explorer's check: file stats only, a
  `.rs` file or a folder inside the project, a `Cargo.toml` in it or above it, and the nearest Cargo root inside
  `CargoCoverage` (hidden, `target`, `node_modules`, `build` and `out` folders count only on the way down to that root:
  `src/build/` of a package applies, and a path in `target/` is answered "No tests here." by the mapping).
  **Paths.** `cargo metadata` runs on the real path of the root, so the workspace holds real paths, while the editor
  tabs and the explorer use the form the project was opened under (a link on the way: `/tmp` on macOS). The window
  compares paths in its own form, so everything a request hands to it comes back in that form (`WindowForm`: the
  workspace root's real path is replaced by the root as the window names it): the folder and the unsaved root, the
  files links resolve to, the files navigation opens, and a terminal launch's folder. The mapping matches on the real
  path of the given path (resolved as far as it exists, so an unsaved, deleted file still maps). For a runnable the
  root rust-analyzer gives may be real: the window's root is the nearest folder above the editor's file, as the window
  names it, whose real path equals the real path of the given root; there is none: the given root. This is read on the
  lookup executor, as the other mapping is.
- **Gutter ▶ and editor menu** (`rust-tests`, package `editor`). `RustTestsContribution`, a window
  `IntelligenceContribution`, adds a `BindingFeature` to rust-analyzer's bindings with
  `CodeIntelligence.addBindingFeature` (ADR 0145, amendment of 2026-12-20) and a `CodeEditorExtension` for `.rs`
  editors; the two meet in a per-editor list of runnables kept weakly by editor. Requests: `experimental/runnables`
  with the document only, while the binding is served and the session `Running` with its documents open again: at
  once, 500 ms after the last change, and again when the server (re)starts, from the session's `onConnected`, not on
  seeing `Running`: the session tells its state listeners `Running` before it reopens the documents, and a request
  sent then reaches rust-analyzer before the file's `didOpen` and is answered "file not found"
  (`runnables-startup.jsonl` L4..L21; the real app showed no ▶ until an edit). Asked again, at once, each time
  rust-analyzer's `experimental/serverStatus` says quiescent after one that did not, the first one a binding hears
  counting as such (`LanguageServerSession`'s `onNotification`), so a file opened while the server loads hears the end
  of that load (`runnables-opened.jsonl` L37..L254) for one more request at the start. While it reloads, e.g. after a
  Cargo.toml change, it answers complete but for the workspace before the reload, with nothing that tells such an
  answer from a current one (`runnables-reload.jsonl` L237 names the binary `demo`, L396 after the quiescent status
  `renamed`). A change or a quiescent server cancels the pending
  request, so an answer to an old text or workspace never lands. An answer from before the load (entries but none with
  `args.workspaceRoot`, as recorded in `runnables-early.jsonl` L24) or an error answer is asked again after 1, 2, 4, 8
  and 16 s, then every 16 s while the file is served and the answers stay so, so a long first load does not leave the
  file without ▶ until an edit.
  Between an edit and the next answer the last answer's ▶ stay on their lines; detaching or a stopped server clears
  them. The ▶ column is `test-runs`' `RunGutter` (package `editor`), for any language: it shows the marks by line of a
  `RunMarks`, which `rust-tests` fills with the runnables, one per name line, the narrowest when several share it. An
  editor gets one gutter column for its life (columns cannot be removed); the shown rows are created again
  (`refreshGutter`) only when the mark of a shown line changed, so typing inside a test rebuilds nothing. A ▶ is the
  Compose file's run mark: a 7 by 9 px triangle in a 14 px box, theme colour in `run-gutter.css` (an MD2 `play` at 12 px
  drew a 6 px triangle). Its tooltip is the menu label, a primary click runs it, and the gutter cell takes the press, so
  the caret stays. The context menu offers the innermost runnable holding the clicked line, then "Run Tests in File"
  when `RustTests.appliesTo` accepts the file: one menu provider makes both items, so their order and the single "Run
  Tests in File" do not depend on the order the extensions run in. `RustTestLauncher` maps a `RustTestLaunch`: tests to
  `TestRuns.run` from the editor's side (`RustTests.sideOf`, wired by `ide`), a terminal command to
  `CargoViews.runInTerminal` after the unsaved question of a test run under its folder (`TestRuns.askToSaveUnder`, verb
  Run: titled Run, Save and Run, Run Saved Version(s), Cancel the default), a problem to `TestRuns.showNotice` with
  Review… (`reviewTrust`), Install Rust… (rustup's command in the Install Rust terminal of the project, or of the home
  folder once the project closed before the answer) and Retry: for no cargo it forgets the missing toolchain, then
  launches again; for a failed or stopped load it loads the root again (`CargoSession.load`), then launches once that
  load ends.
- **Navigation details.** The module path of a test names the longest prefix that has a file below the target root
  file's folder (`a/b.rs`, `a/b/mod.rs`); the rest are inline `mod` blocks found by a line scan (comments skipped, whole
  words), then `fn <name>`; not found: the file's first line. A doc test opens the file and the line of its name
  (`(line 6)`, the opening fence). Lines are 1-based, as `TestRuns.openFile` takes them.

## Consequences
- Other languages get a Tests tab by writing a parser and building requests; the engine and the view stay generic.
- Without JSON output there are no per-test times and no running tests for Rust, and the parser depends on
  libtest's plain text, which is stable but not a contract; the fixtures of the spike pin it.
- In a terminal, tools colour and draw progress as for a person; the engine drops the three kinds of escape sequences
  and keeps a line's last frame, so parsers get clean lines. Other sequences (rare: a lone `ESC` and a letter) stay in
  the log.
- The pseudo terminal settles what the pipe showed: the run no longer takes the foreground of the terminal Thoreau was
  started from. It costs the module a pty4j dependency and two platform threads per run (output and end), and stdin
  gives one end of file instead of being closed.
- After a stop, a command line of several commands goes on with the next one for up to 2 s, until the kill; the Rust
  side runs one command.
- What a process left behind in the background prints after the shell ended is lost; a test command that ends waits for
  what it started.
- A ▶ or "Run" of a binary reuses the terminal tab of its name: the window sets `CargoViews.runInTerminal` to
  `WindowTools.runInReusedTerminal` (`ide`'s `ReusedTerminals`), which keeps name → tab for the tabs it opened itself
  (no match by title) and counts one only while it is open. An ended tab (`Terminals.hasEnded`) is replaced once the
  new one has started, so a failed start keeps it; the new tab opens at the end of the old one's side
  (`EditorArea.isOnRight(tab)`, `openOnSide`), selected; the exact index is not kept. A running one asks "<name> is
  still running. Stop it and run again?" (Stop and Run, Cancel default, owned by the window) and is closed before the
  new one starts, as the new run may need its port or cargo's lock: a failed start then leaves no tab.
  `ide`'s `WindowTestRuns` wires `TestRuns` and `RustTests` (Tests tab beside the source, `openFile`, unsaved
  files, dialog owner) and the explorer's "Run Tests". Retry after a failed load loads the workspace again, so a
  fixed cause needs no detour through the Cargo view; an unfixed one fails again.
- The ▶ show only once rust-analyzer serves the file and has loaded the workspace; while it indexes, a Rust editor has
  the menu's "Run Tests in File" only.
