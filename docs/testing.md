# Testing

## Two kinds of tests
| Kind | Where / how | Needs display |
|------|-------------|---------------|
| Unit tests | `src/test/kotlin`, Gradle task `test` (JUnit 5 + kotlin-test) | no |
| UI tests | Same source set, class annotated `@Tag("ui")`, run by Gradle task `uiTest` (TestFX) | yes |

`./gradlew build` runs both (`check` depends on `uiTest`, or on its two parts, see below). With `-q` the output is only errors and failed tests, each
with its exception and stack trace up to the test (`testLogging` in the root build); passed tests print nothing. The `uiTest` task is defined once in the root
`build.gradle.kts` and uses software rendering (`-Dprism.order=sw`). Tests of parallel modules on one display took each
other's window focus and closed each other's popups, so each running `uiTest` task gets a display of its own from a
pool (ADR 0081), given as `-Psluide.uiDisplays=:99,:100,…`; without it the pool is just `DISPLAY` and the tasks run
one at a time (CI). A module whose UI tests would take longest alone (git-log) runs them as two tasks, `uiTestPart1` and
`uiTestPart2`, split by a class name pattern in the root build's `uiTestSplits` (ADR 0082). `uiTest` still runs all its
classes and takes `--tests`; `./gradlew build uiTest` would run them twice. `-x uiTest` leaves out the parts too.

Unit tests run one class after another in one JVM, with two exceptions that wait on child processes or the file
system rather than the CPU: the git module's `test` runs in three forks (`maxParallelForks`; its global log sinks are
per JVM, so forks keep them apart), and `FileWatcherTest` runs its tests concurrently (`@Execution(CONCURRENT)`,
enabled by `junit-platform.properties` in file-watcher's test resources; every other class stays same-thread).

## Running a subset
Subagents verify with subsets; the full `./gradlew build` is the main session's final gate (delegate skill).
`.claude/scripts/verify.sh` does a subset in one call: `spotlessApply`, compiles all main and test code, runs the
targets and prints a short digest (compile errors, counts per task, failures with their `dev.sluide` frames,
`check-tests.sh` findings), the full log in `build/verify/verify.log`. Targets are test class names or globs, matched
against the test file's name and the class in it that holds the tests (sent to `test` or `uiTest` by `@Tag("ui")`; a
name that exists in two modules runs in both), `'Class#test method name'` for one test method (not a parameterized
case), `:module` paths for a module's unit tests, and `--changed` for the
unit tests of every module changed against master plus the related test classes. `--list` prints what the targets
resolve to and stops before formatting and Gradle.
It sets up the display (`--display N`), uses `--no-daemon` in worktrees and ends with `verify: OK`, `FAILED` (also
when a named class has no result) or `INCOMPLETE` (UI tests not run); `OK (compiled only, no tests run)` when
`--changed` found nothing to test. `--no-format` leaves the sources alone (reviewers). Gradle arguments after `--`
must not skip test tasks (`-x`): old passing results of the skipped classes would count.
`.claude/scripts/related-tests.sh [files]` lists the test classes that name the types and top-level functions
declared in the given (by default: the changed) files, per module and task: public names in every module, `internal`
ones in the file's own module. A name used by more than 25 test files is reported as skipped; `verify.sh --changed`
shows those lines: only the unit tests of the changed modules still run, so the UI tests of such a name and its
tests in other modules must be named as targets. `--changed` refuses when it would run more than 12 UI test classes;
name the classes then.
```bash
.claude/scripts/verify.sh --display 111 --changed GitLogWritesRefsUiTest  # what an implementer runs
.claude/scripts/verify.sh 'MainWindow*' :modules:git                  # a pattern and one module's unit tests
./gradlew testClasses -q                                              # compile all main and test code
./gradlew :modules:git-log:test -q                                    # unit tests of one module
./gradlew :modules:git-log:uiTest --tests 'GitLogWritesRefsUiTest' -q # one UI test class (needs DISPLAY)
./gradlew :ide:uiTest --tests 'MainWindow*' -q                        # UI test classes by pattern
```

Tests against a real external tool are opt-in, so that the build does not depend on what runs on the machine.
`RealEngineSmokeTest` (module `docker`) runs the Docker CLI against the local engine only with
`SLUIDE_DOCKER_SMOKE=1` set, and still skips itself when `docker` is missing, the engine does not answer or no small
image (`bash`, `debian`, `alpine`, `busybox`) is present; it creates and removes one container of its own:
`SLUIDE_DOCKER_SMOKE=1 ./gradlew :modules:docker:test --tests 'RealEngineSmokeTest' -q`.
`RealDatabaseSmokeTest` (module `databases`) runs the JDBC sessions against PostgreSQL 17 and MariaDB 11 only with
`SLUIDE_DB_SMOKE=1` set, and skips itself when `docker` or the image (`postgres:17-alpine`, `mariadb:11`) is missing;
its fixture `RealDatabases` starts one container per kind on a 127.0.0.1 port and stops it afterwards:
`SLUIDE_DB_SMOKE=1 ./gradlew :modules:databases:test --tests 'RealDatabaseSmokeTest' -q`.
`RunnerScriptRealPytestTest` and `PythonRunRealPytestTest` (module `python-tests`: runner.py alone, and a whole run from
the launch to the results tree) run only with `SLUIDE_TEST_PYTEST=<a python that has pytest>`:
`SLUIDE_TEST_PYTEST=$PWD/.venv/bin/python ./gradlew :modules:python-tests:test --tests '*RealPytestTest' -q`.
`KokoroEngineRealTest` (module `speech`) synthesizes one sentence with the real Kokoro model only with
`SLUIDE_KOKORO_SMOKE=1` set, and skips itself when the model files are not in `~/.sluide/models/kokoro-v1.0/` (or
`SLUIDE_KOKORO_MODEL_DIR`) or espeak-ng is missing; `SLUIDE_KOKORO_WAV=<file>` also writes the audio:
`SLUIDE_KOKORO_SMOKE=1 ./gradlew :modules:speech:test --tests 'KokoroEngineRealTest' -q`.
`OpusMtEngineRealTest` (module `translation`) translates with the real Opus-MT models only with
`SLUIDE_OPUSMT_SMOKE=1` set, and skips a case whose Medium models (de-en, en-de, en-sv, en-zh) are not in
`~/.sluide/models/opus-mt/`; it checks the placeholder form against every probed pair and prints each translation with
its time: `SLUIDE_OPUSMT_SMOKE=1 ./gradlew :modules:translation:test --tests 'OpusMtEngineRealTest' -i`.
`JShellRealTest` (module `jshell`) runs the JShell agent process on real JDKs only with `SLUIDE_TEST_JSHELL` naming
JDK homes (separated like a class path): a value, a stopped endless loop, `System.exit`'s status, no agent or execution
JVM left after `close()` or a killed agent, and a runtime without `jdk.jshell`:
`SLUIDE_TEST_JSHELL=/usr/lib/jvm/java-25-openjdk-arm64:/usr/lib/jvm/java-21-openjdk-arm64 ./gradlew :modules:jshell:test --tests 'JShellRealTest' -q`.
`RustAnalyzerRealTest` (module `rust-editor`) starts the real rust-analyzer that `SLUIDE_TEST_RUST_ANALYZER` names
through the spec and the real `LanguageServers` on a temporary Cargo project without dependencies, and skips itself
without the variable or without a cargo that `CargoToolchains` finds: the load reaches a quiescent, healthy status, a
hover over `String::from` shows its signature, and the check builds in `target/rust-analyzer`; the same variable makes
`RustAnalyzerSmokeTestTest` check that executable:
`SLUIDE_TEST_RUST_ANALYZER=/path/to/rust-analyzer ./gradlew :modules:editors:rust-editor:test --tests 'RustAnalyzerRealTest' -q`.

## Display handling
- **Linux without `DISPLAY` and without `CI`:** `uiTest` is *skipped* (not failed), so a headless sandbox stays usable.
  Skipped is not verified: `verify.sh --display N` sets up the display itself; by hand, run
  `.claude/scripts/setup-display.sh`, `export DISPLAY=:99`, then the `uiTest` classes you need ("Running a subset");
  only the main session's final gate runs all of them, with `.claude/scripts/full-build.sh`. It sets up (and if needed
  repairs) displays `:99` upwards first, `SLUIDE_UI_DISPLAYS` of them (default 8, about 9.5 GB in use at peak; set it
  lower on a smaller machine), and passes them to Gradle as the pool. `DISPLAY=:99` is enough for single classes.
- **CI:** `CI` is always set, so a missing display fails loudly. The Linux job runs Gradle under `xvfb-run -a`;
  the macOS jobs of CI and release skip `uiTest` (about 30 minutes there). The *macOS UI tests* workflow
  (`.github/workflows/macos-ui-tests.yml`, started by hand) runs them on the native macOS display.

## Choosing the test level
A behavior is tested once, at the lowest level that can see it
([ADR 0084](adr/0084-testability-logic-out-of-controls.md)).
- **Does it need a scene?** Only rendering, focus, event routing (a press that must not reach a parent), bindings
  and WebView/WebKit behavior do. Texts, enable states, validation messages, path logic, sizes, key-to-action mapping
  and what gets read or written do not: they are unit tests.
- **Logic sits in a control?** Extract it rather than write a UI test: an `internal` pure function
  (`missingMessage`, `counterText`, `zoomKeyAction`, `checkedSize`), a plain class beside the view
  (`IgnoreDotsTracker`, `EnvFileWriter`, `ScrollRouting`), or an FX-free host the view builds and a test fakes
  (`ExplorerEditHost`, a class of function properties; `FakeEditHost` in the tests). Keep one UI test per such
  connection that fails if the view stops calling the logic (save → lookup again, move → `moved`, dispose → late
  answers dropped); the logic's cases stay in the unit test.
- **Generic helper?** Capturing a logger's records (`LogCapture`) and strings that collide in `hashCode`
  (`collidingWith`) come from the `test-support` module (`testImplementation`, ADR 0186), not from a copy; fakes of a
  module's own domain stay in its `testFixtures`.
- **Search before adding.** Grep for the asserted message, the function and its test class; extend that test instead
  of adding a second one. Shared code (the fold tree of JSON/XML/YAML, `ZoomControls`, `FoldControls`) is tested in
  one place, with one smoke test per preview that uses it. Feature behavior is tested in its module; `ide` tests only
  the wiring between modules.
- **Same test, other input:** one `@ParameterizedTest` (`@ValueSource`, `@MethodSource`, `@CsvSource`) instead of
  copies.
- **Red before green** ([ADR 0178](adr/0178-red-before-green.md)). Stubs of the brief's new signatures return a
  neutral value (an empty list, `null`, `false`, an empty body), not `TODO()`, so a test's first run with
  `.claude/scripts/verify.sh <TestClass>` fails on its assertion. Order matters for guards: a test of a range check
  written while `modeOf` already rejected the same input stayed green with the check removed. Existing behavior
  (moved code, whose diff counts only changed lines, and gap tests; a refactor's added lines are mutated in change
  mode): run `.claude/scripts/mutation-check.sh --display <N> --whole <base> <production file>` before and after the
  new test; the test must kill the mutants on the lines it targets. A unit test: both runs `--unit-only`. A UI test:
  the before run `--unit-only`, the after run with the UI stage (`--displays`, `--ui-tests <the test's class>`).
  A break check by hand stays only for what pitest cannot mutate (removing an inlined `filter { }`, a `close()` call,
  an inline function of ours used only from another package or module): copy the file, break it, see the test fail,
  restore from the copy. Run its test under `timeout 600`: a broken path can end in a dialog that blocks the FX
  thread, and a run the limit ends is a hang, not a red.
- **The mutation-check script** ([ADR 0185](adr/0185-mutation-testing-with-pitest.md)).
  `.claude/scripts/mutation-check.sh [options] <base> [file...]` (usage and output: its header) runs pitest over the
  production lines the commits since `<base>` add (`--whole`: every line of the given files). Stage 1 runs the
  module's unit tests; stage 2, the UI stage (Linux only; elsewhere the summary says "preliminary"), runs the test
  classes `--ui-tests` names, or all the module's tests, over the files that still have survivors. A run can outlast
  one Bash call: start it with `--detach` and call `--wait` until the exit code is not 5. It refuses uncommitted
  changes in the files it mutates, so a survivor's fix is a `fixup!` commit before the next run; the same call again
  (with the files it concerns appended) reruns it. When the stages run ([ADR
  0189](adr/0189-mutation-ui-stage-once-after-review.md)): `--unit-only` after the last commit and after review fixes
  (its survivors include what only a UI test kills; the report names those as left for the UI stage), the full run
  once per package after the review, with `--displays N,M,O,P` (one UI worker per display) and `--ui-tests A,B` (only
  the package's UI test classes; a kill by another class shows up as a survivor). Reruns after the first complete run
  append the files they concern; a package without UI test classes skips the full run; what the full run leaves is
  handled in one pass and rerun once, naming its files and classes, and what that leaves is reported as known gaps
  instead of rerun (ADR 0189, amendment 2026-11-21: in the JShell round the unbounded loop cost about 7.5 h after the
  reviews' approvals). Every SURVIVED or no-coverage mutant is killed with a sharper input or test, removed as dead
  code, or reported as equivalent with the input that cannot tell it apart. A mutant the UI stage covered but did not
  kill keeps its unit-stage label in the summary ("no coverage" or SURVIVED): read its UI status in
  `logs/<module>-ui.xml` before calling it a pitest limit (ssh prompts round, 2026-11-27). A timeout is not a kill
  unless the mutation visibly makes a loop endless or an allocation unbounded; name that per timeout. `--accept
  <path>:<line>[:<Mutator>] <reason>` records such an equivalence or timeout in `build/mutation-check/accepted.tsv`;
  later runs list it as `accepted` and skip it until its line changes. Not mutated (accepted gaps): removing an
  inlined `filter { }` (its predicate always true), `close()`, an inline function of ours used only from another
  package or module (0 mutants on its lines).
- `.claude/scripts/check-tests.sh [files]` reports fixed sleeps without a reason (poll intervals inside a `while`
  loop do not count), synthetic OS input without a `//` reason, `waitForFxEvents()` right after `interact` and test
  classes over 800 lines; a hook runs it on newly written test code. `.claude/scripts/test-times.sh` lists task
  times and the slowest classes from the last test results.

## Writing UI tests
- A `DragEvent` needs a `Dragboard`, whose constructor is package-private: `TestDragboards.of(content)`
  (`editor-core`'s test fixtures, `javafx/scene/input/TestDragboards.kt`) makes one so a test can fire a real
  `DRAG_OVER` or `DRAG_DROPPED` at a node, also one whose handler accepts it: every transfer mode is offered. It works
  only while JavaFX is on the test classpath, not the module path, and it uses package-private
  `Dragboard.createDragboard` and internal toolkit API (`TKClipboard`, `Toolkit.createLocalClipboard`), so a JavaFX
  upgrade may break it. A `WebView` keeps the content of the first drag: use a new one per drag, unless that is what
  the test is about.
- Use `@ExtendWith(ApplicationExtension::class)`, build the real component in a `@Start` method, and inspect it
  through the scene graph (`robot.lookup(".tree-cell")`), on the FX thread (in `interact`, or a fixture's `onFx`) while
  the scene can still change ("Lookups off the FX thread" under Portability). Examples: `FileExplorerViewUiTest`,
  `MainWindowProjectUiTest`.
- Change state via `robot.interact { ... }`, not via synthetic mouse/keyboard input (`robot.clickOn`, `type`,
  `moveTo`, `scroll`). Synthetic input needs OS permissions on macOS and is flaky on virtual displays. `interact`
  already ends with `WaitForAsyncUtils.waitForFxEvents()` (TestFX 4.0.18); call that again only after work outside
  `interact`, e.g. a file written by the test.
- Wait on a signal, never a fixed sleep: an idle barrier of the subject's executor (`readersIdle()` in git-log,
  `commitReaderIdle()`), a latch in a fake, a log line, or a sentinel (a second watch that must have seen a later
  change before a "nothing reported" check, as in `FileWatcherTest`). A short sleep as the interval of a loop that
  re-checks its condition until a deadline is such a wait. A negative check that has no signal keeps a short sleep
  (about 200 ms) with a comment saying why. Debounces and delays the test does not test become constructor
  parameters with the real value as default (`CodeView(highlightPause)`, `GitCli(stopGrace)`, `dragExpandDelay`).
- To test real mouse handling (e.g. a press that must not reach a parent), fire `MouseEvent`s at the node with
  `Event.fireEvent` instead of calling `Button.fire()`, which skips the mouse handlers. Example: `fireMouse` in
  `EditorAreaUiFixture`. Fire at the node a pointer would hit, not at the skinned control around it: the PDF
  selection's tests fired drags at the page column's `ScrollPane`, so they passed while the scroll pane's viewport
  consumed every real drag and selecting by dragging did nothing in the app (`PdfSelectionUiBase.fire`).
- A UI test that fails only in long runs (the whole task, not the class alone) can show a real ordering bug, not
  load: the PDF view's focus test failed so because the pages were not in the scene yet when the focus was asked for
  (a `SplitPane` adds its items when it is skinned, a pulse later). Reproduce it with the whole task and log the
  state before calling it flaky.
- Assert the state a view starts in, before the test changes anything: a view whose tests all add a second item
  first can hide that the first one never shows (the Databases console's results).
- Don't call a `ContextMenu`'s `onShowing` by hand in a test: JavaFX never shows an empty context menu, so a menu
  filled only on showing never opens in the app (the Databases object tree). Read its `items` as the app would.
- `lookup(...).queryAllAs(...)` returns nodes in no particular order; sort (e.g. by `TreeCell.index`) before asserting.
- Native dialogs (`DirectoryChooser`) cannot be driven by TestFX; test the logic behind them (`ProjectService`).
- A UI test that drives a flow which can end in an error or question dialog replaces that seam (records the errors and
  asserts none): a real `Alert` blocks the FX thread, so a broken path hangs instead of failing, and a mutation run's
  UI stage times out on it (New Scratch from Clipboard hung 32 minutes with the clipboard read removed).
- Large UI test subjects are split by topic: an abstract `<Subject>UiFixture` (fake sources, `@AfterEach`, helpers)
  and one `<Subject><Topic>UiTest` per topic (`GitLogView*`, `GitLogWrites*`, `EditorArea*`, `FileExplorerView*`,
  `MainWindow*`).
  ApplicationExtension only finds `@Start` on the test class itself, so each topic class declares `@Start` and calls
  the fixture's `startView`. Read the fixture and the one topic class you work on; add new tests to the matching topic
  class, or a new one when a topic grows past about 800 lines.
- Drags inside one window use plain mouse events (`TabStrip`, the explorer), not `startDragAndDrop`: on Linux, GTK's
  drag loop leaves a pointer grab, so a dialog opened after a platform drop gets keys but no clicks. UI tests with a
  seam instead of the dialog never see this; check anything that opens a dialog after a gesture in the real app.
- Fake language servers (`FakeLanguageServers`, `FakeServer`): a request cancelled before the session's outbound
  thread sent it never reaches the fake, so "the server got n requests" after a latest-wins sequence depends on
  timing. Wait for each request to arrive before the next step cancels it (`CompletionModelTest`), or assert on the
  last request only.
- A test of a click that moves the caret (Shortcut+click, a link) places it where a plain click would land elsewhere:
  the editor's mouse events fired in code-editor UI tests put a plain click's caret on the line above, same column
  (`SourceSymbolsUiTest`), so a jump target there cannot fail the test.

## Fakes of external servers
A fake that behaves unlike the real server (ADR 0178, "Evaluation") makes tests and code agree on the same wrong
picture, which neither a red step nor a mutation run can see. A fake of a server is therefore built from what the
server really sent:
- Record once against the real server: in the spike (the `spiker` records into its scratch folder, and the owner package
  the plan names copies the recordings in) or in the engine package (it records in place). The client starts
  `.claude/scripts/record-lsp.sh <log>.jsonl -- <server command>` as its server command (the script only sees traffic
  it sits between) and sends the `initialize` Thoreau sends, since a server answers other clients differently. The
  script passes the traffic through unchanged and logs each message with its direction (`in` to the server, `out` from
  it) and time, in a fresh file per run; exit 3 means a cut recording. Record the cases the tests rely on: import a
  project, change a build file, remove and re-add a folder, a failing request. Send the requests in the order the
  window sends them (open a file before the server has loaded, as the first `.rs` file starts rust-analyzer), and
  record error answers too: a fake that answers every request found nothing while the real start answered "file
  not found" and the editor showed no ▶ (Rust tests round).
- The log is scrubbed for committing: `--placeholder /tmp/demo=PROJECT` (one per path: the project, a JDK, the spike's
  scratch folder, whose path holds the user's name) turns a path and its file URI into `${PROJECT}`, the home folder
  always becomes `${HOME}`, and `processId` becomes null. The fake puts its own paths in, so the recording replays on
  any machine and OS. Grep the log for your user name before committing it.
- Commit the recordings with a `README.md` line per file: the tool's version, the command, what was done. Neither the
  recordings nor the README lines hold an absolute path or a user name.
- The recording is the source of truth; a spike's fake contract is a reading aid that cites its lines, and each of
  its statements has to match the lines it cites. The fake replays
  a recording's `out` messages in their order and counts, keyed by the `in` messages the test sends; assertions about
  "what the server does" cite the recording. A behavior no recording shows gets a new recording.
- When the server changes version, record again and let the tests show what moved.

## WebView pages
What a WebView or a stylesheet paints can be wrong while every data check passes. In the ebook round, tests that
asked WebKit "is the highlight set?" passed while removed highlights stayed painted, search snippets were black on
dark (a `.text` selector: a plain `Text` node has no style class) and the generic `serif` font rendered sans.
- Test a mechanism's paint once where it lives (`TextMarksUiTest` snapshots the web view), and each page stylesheet
  that styles it once more (`EbookPagePaintUiTest`, `PreviewHighlightUiTest`): sample pixels of a marked word, or
  read the computed style. Wait on frames or a pulse, never a fixed sleep.
- The WebKit of JavaFX does not invalidate the paint of a CSS Custom Highlight that is replaced or removed
  (`CSS.highlights.set/delete`): the old range stays painted until it scrolls out of view and back. `text-marks.js`
  sets `opacity: 0.999` on the spans the old and new range touch and takes it back in the next animation frame (a
  repaint without layout; `outline-color` and a no-op change do not repaint).
- A page's `<meta>` CSP is enforced with `engine.loadContent`; test the policy on a WebView once (an injected inline
  handler must not run), not only its string.
- A preview that updates in place (MORPH/SWAP, ADR 0209) loads no page on a save or live update: `loadWorker` is
  already `SUCCEEDED`, so waiting for it returns before the new page is in, and checks that also hold on the old page
  pass vacuously (found in the live preview round). Wait for what the update brings: `shownText` equal to the
  expected text, the `.preview-problem` notice, or the new content in the DOM.

## Portability: CI runs Linux x64 and macOS
The sandbox is Linux on ARM with fast cores; CI (`.github/workflows/ci.yml`) runs the full `build` on slower x64 Linux
runners and `build -x uiTest` on macOS, and the user only sees those failures after pushing. Every case below broke
CI once.
- **Fonts:** UI tests that measure or paint text expect DejaVu, JavaFX's default font on CI's Ubuntu. A sandbox
  without `fonts-dejavu-core` falls back to Nimbus Sans, and `GitLogViewGraphUiTest`, `EbookPagePaintUiTest` and
  `EpubFileViewUiTest` fail (2026-12-04); the sandbox kit installs it (`.sbx-kit/thoreau-dev/install.sh`).
- **Linked temp folders:** on macOS `/var/folders/...` is a link to `/private/var/folders/...`. When the code resolves
  links (the file watcher reports real paths), compare against `tempDir.toRealPath()`. A missing file has no real
  path, so code comparing real paths handles missing files first (the real path of the nearest existing folder plus
  the rest, as `GradleSession`'s and `CargoSession`'s `realPath`: falling back to the unresolved path failed every
  save of a missing Cargo file on macOS, 2026-12-12); test such code with a project reached through a
  `Files.createSymbolicLink` (`BindingRenameFileStatesTest`; `CargoSessionFixture` puts every test's project behind
  one), which fails on Linux too.
- **Few cores:** the macOS runner has 3 cores, so the common `ForkJoinPool` has 2 threads. Code that must not stall
  never waits on `Process.onExit()` or other default async completions (git cancel once hung until its timeout).
  Reproduce with `-XX:ActiveProcessorCount=3`.
- **Stack depth:** x64 runners overflowed a recursion of 1000 levels that passes here. Keep nesting caps modest
  (previews use 200-250) and try a deep case with `-Xss512k`.
- **Time limits:** runners are 4-12 times slower than the sandbox. A performance test asserts how time grows (e.g. 2x
  input, at most ~3x time), compares with a smaller case in the same run, or keeps a margin of 10x over the local
  time; so does a hang guard (`future.get(timeout)`) around a big input, and a fixture that must fit a time budget of
  the code (a regex budget) sits far inside it. Measure the growth in the test thread's CPU
  time (`ManagementFactory.getThreadMXBean().currentThreadCpuTime`), not `System.nanoTime()`: the larger input
  triggers young GCs the smaller one misses, and their pauses grow with fewer GC threads (a linear scanner measured
  9x for 4x the text on the 3-core macOS runner). Reproduce with `-XX:ActiveProcessorCount=3` and `-Xlog:gc`.
  Code that measures itself and changes course (a preview's live updates turn off after one took over 500 ms, ADR
  0209) does so on a runner too: a test of something else gives it a limit far out of reach (`liveLimit`;
  `MarkdownMermaidUiTest`, 2026-12-11). Reproduce by adding to the measured time in a throwaway change.
- **Output held open by a left-behind process:** a stand-in script that ends at once while a background child holds its
  output pipe (`(sleep 20 &)`) is "complete" about once in a hundred runs: the JDK drains and closes the pipe of a
  process that ends before its reader is blocked in `read`. Let the script wait 0.3 s (`sleep 0.3`) before it ends, so
  that the reader is reading. It is a fixed wait because no signal can show that the JVM's reader is blocked in `read`.
  A child that writes after git ended waits for a signal instead (`while kill -0 $$ 2>/dev/null; do sleep 0.01; done`:
  its parent shell is gone), so the write comes after the end, never before.
- **Closing a pipe a reader is blocked on:** on macOS closing the stream wakes the reader at once (it reads nothing);
  on Linux it stays blocked until the process holding the pipe ends. A test of code that abandons such a reader
  expects its late result at any time, before or after the assertion: `SecretToolBackendTest` asserts the non-empty
  zeroed arrays and lets the held pipe's reader add an empty one. Reproduce the macOS order by ending the holder and
  waiting for the reader threads before asserting.
- **Acting before a stand-in script ran:** a process starts slower on the macOS runner, so a test that kills a stand-in
  script, or fails its reader, right after starting it may kill the shell before its first command ran: a pid file it
  was to write never appears. Let the script print a line after the step the test relies on, and act only once the
  line was read (`DockerProcessesTest`). Reproduce with a `sleep 0.3` before that step.
- **Timers racing a slow step:** a test whose real timer must run out after some step of the code under test (a
  watchdog that kills the `dot` a render started) loses the race on a slow runner when the step comes late: the
  macOS runner was still preparing a class diagram when the 2 s timer ran out. Hand the code a held-timer executor
  and fire the timer once the step is seen (`DotWatchdogTest`, `HeldTimers`). Reproduce with a `Thread.sleep`
  before the step.
- **Several steps within one real pause:** two edits in two `interact` calls are not "within" a 300 ms debounce on a
  slow runner: the pause ran out between them, and a test that counted one scan saw two (`PythonTestsContributionUiTest`,
  2026-12-22). Test how changes gather with a held delay in a unit test (`PythonScansTest`, `HeldDelays`) and the real
  timer's cancel once (`FxDelayUiTest`); where a UI test needs both changes in one pause, make them in one FX step
  (`RustTestsContributionUiTest`, `KeyPathStatusUiTest`).
  Reproduce with a `Thread.sleep` longer than the pause between the steps.
- **Seeing the wrong run of a stand-in:** code that starts the same executable several times (PlantUML runs `dot -V`
  twice right before each layout `dot`) shows a short-lived run first. Here the gap to the next run is 3 ms; on the
  macOS runner a test that waited for "a fake `dot` runs" caught a `-V` and fired the watchdog before the layout
  started, so there was nothing to kill and the render hung. Let the stand-in mark the run the test means (a file it
  creates in that branch) and wait for the mark. Reproduce by making the other runs slow (`usleep`) and acting once
  the caught process ended (`onExit().join()`).
- **Git encodings:** git converts commit messages to `i18n.commitEncoding` differently per OS (iconv). Tests read
  messages with `--encoding=UTF-8`, as the app does.
- **File watching:** the macOS JDK polls (every 2 s, by path, mtime per entry): late events, no events for a folder
  deleted and recreated in between. Tests with a real `FileWatcher` hold under that or are skipped on macOS with an
  `os.name` assumption and a reason.
- **Gaps between FX steps:** a test thread that polls a state set on the FX thread (`awaitRunning`) and then queues
  work races whatever the background thread dispatches next; under load the work lands in between (a binding opened
  and pulled, then re-opened and pulled again by the late connection announcement). Announce what belongs together in one FX step, and reproduce by
  widening the gap with a temporary `Thread.sleep` on the background thread; a regression test drains a queued
  dispatch one step at a time (`LanguageServerRacesTest`).
- **State before side effects:** code that publishes a state and then, still in the same step, schedules or kills
  something (a crashed language server shows `Restarting` before its retry is scheduled and before the old process
  is killed) lets a polling test see the state first; on the macOS runner `runNext()` found no retry due. Wait on
  the side effect itself (`FakeScheduler.runNext` waits for a due task; `awaitTrue { destroyed }`), not on the state
  alone. Reproduce with a temporary `Thread.sleep` right after the state is set. The same holds for a test listener
  that signals and then throws: the code logs the throw only after the listener returned, so wait for the log record
  (`JShellSessionLifecycleTest`), not for the signal; reproduce with a `Thread.sleep` before the log call. When the
  later step sets what a lock-free getter reads (a reading reported `FINISHED` while `position()` still saw it
  running), it is a product bug: let the getter read the published state itself. Reproduce with an event executor that
  returns only once the event ran (`PromptExecutor`, `ReadingSessionTest`).
- **Acting before a background open finished:** a view that opens its file on a worker (the PDF view: render
  document first, then the text worker) drops or empties requests made before the open, as the app's callers never
  make them. Here the open wins the race to the test's next step; on the x64 runner `PdfHooksUiTest` asked for a page
  text first and waited 30 s for a callback the reopen had dropped. Wait for the open document (`view.info`) before
  asking. Reproduce with a render executor that sleeps before each task.
- **Rows beside the one a list scrolled to:** `scrollTo(row)` on a `ListView`/`TreeView` (or its flow) promises only
  that row; whether it lands at the top or the bottom, and so which neighbours show, depends on how many layout passes
  ran in between. On the x64 runner `PdfSideThumbnailsUiTest` found row 13 at the bottom where the test expected row 14 below
  it. Bring the row the test clicks into view itself (`list.scrollTo(14)`). Reproduce by running the class with every
  core busy (`nice` busy loops).
- **A control's first pulse:** a control put into the scene in the same step as what the test waits for gets its skin
  only a pulse later: the PDF side panel opens when the document arrives, and page 0 may render first. The outline's
  follow was dropped before the tree had a skin (a product bug: it now scrolls at the tree's next layout), and the
  side panel tests used cells that did not exist yet ("no cell for Page 60"); they wait for the panel's control
  (`awaitShown`). It failed more often without load (a warm JVM renders fast); reproduce by running the class
  repeatedly in one JVM, or with a temporary delay before the split adds the panel.
- **A point measured before a layout:** a node added above the one the test measures moves it at the next layout: the
  ebook's Read Aloud controls come with the page, their notice above it, and the test measured a click point before
  the page moved down 16 px (`EbookReadAloudUiTest`, "expected 1, was 0"). Wait for the added node's layout (its
  height) before measuring; log the measured node's scene position before and after a forced layout to see it.
- **A rename in two steps:** a background writer that reads a file's name when it writes can land under the old name
  between the re-key of the data and the view being told (a book's reading position, `EpubFileViewUiTest` under load);
  the move and the writes share a lock and the move carries such an entry over (`BookPositionTest`). Reproduce with a
  sleep longer than the save delay between the two steps.
- **Lookups off the FX thread:** `robot.lookup(...)` walks the scene graph on the calling thread. From the test thread
  it races the FX thread changing the same children: under load `EditorAreaDiffUiTest` failed with an
  `IndexOutOfBoundsException` in `Parent.lookupAll` right after a save, whose file change showed the diff anew. Read
  the scene on the FX thread (the fixtures' `onFx`, `interact`). Reproduce by looping the lookup while the FX thread
  rebuilds the nodes (a file rewritten every 250 ms): three failures in 1.3 million lookups, none on the FX thread.
- **Watching a folder anew:** closing a folder's last watch cancels its key, and with it every event not yet
  delivered; a watch renewed after the folder was read loses an entry created in between, and nothing reads the
  folder again (on Linux a parent's watch does not report a new entry in a subfolder). Under load
  `FileExplorerViewEditsUiTest` never showed a file created right after a rename. Watch first, then read: the
  explorer's watches renew a reported folder and its subfolders before reading them (`TreeWatches`; `TreeWatchesTest`
  creates the entry from inside the step through its `isShown` seam), and so does Refresh (`TreeOperations.refreshAll`;
  `FileExplorerViewUiTest` creates it from the `canOpenFile` check that the refresh triggers). The editor area renews
  a file's watch before reloading it (`EditorAreaWatching`; `EditorAreaFileChangesUiTest` writes the file from inside
  the reload, `FailingViewer.afterReload`). Known exceptions, still read first: a folder's first load
  (`FileTreeItem.getChildren`, then `onChildrenLoaded`) and a newly opened file (`EditorAreaOpening`: shown, then
  watched); no input has failed them yet.
- **Synchronous requests in a WebView page:** JavaFX 27's `HTTP2Loader.waitForRequestToComplete` registers its wake-up
  on the response only after sending the request; an answer that came first wakes it on the FX thread before it
  enters its nested event loop, which then never ends. The page never finishes loading, and as the wait sits inside
  WebKit's timer, no page in the JVM gets a timer again (meta refreshes, titles): under load
  `HtmlPreviewUiTest`'s page with synchronous `XMLHttpRequest`s hung, and three later tests of the class timed out
  with it. Test pages use asynchronous requests. Reproduce by repeating the test with every core busy: it hung at the
  19th of 80 repetitions, and every later one failed; with asynchronous requests, none of 80.
- **Media playback:** JavaFX Media on Linux plays through ALSA, and CI runners and the sandbox have no sound card:
  every `MediaPlayer` then fails with "Could not create player!" ("Could not open audio device" with
  `-Djfxmedia.loglevel=debug`). So the root `build.gradle.kts` points the test tasks of the modules that play sound
  (`nullAlsaProjects`: `media`, and `speech` for its audio sink) at a null default device (`ALSA_CONFIG_PATH` with
  `gradle/alsa/null-default.conf`) when `/dev/snd` is missing. The null device has no
  clock: a file "plays" to its end within milliseconds, so the UI tests check states, not positions or timing.
  There are no ffmpeg libraries here, so only WAV and AIFF load; the tests generate a sine WAV (`writeSineWav`).
  To play media in the real app in the sandbox, start it with the same `ALSA_CONFIG_PATH`
  ([ADR 0123](adr/0123-media-playback.md)). A Read Aloud reading on the null device advances sentence by sentence
  (the sentence highlight shows), but its played-frames count jumps per write, so the word highlight cannot be seen
  there. For a real reading, link `~/.sluide/models/kokoro-v1.0` into the throwaway home `run-app.sh` prints
  (espeak-ng is installed with apt): Download in the tab then finds the files and the notice goes away.
  For a real translation, link the pair folders of `~/.sluide/models/opus-mt/` (`de-en`, ...) into
  `<home>/.sluide/models/opus-mt/`; a model the app downloads itself lands in the throwaway home and is gone after
  `--stop`. The catalog's URLs and sha256 values download them by hand (`curl -L`, then `sha256sum`).
- **Runner I/O faults:** a macOS job that ends in `NoClassDefFoundError` caused by `IOException: Illegal byte
  sequence` (and setup-gradle's "EILSEQ: illegal byte sequence, read") lost file reads on the runner: the Gradle
  client died before printing which task failed and why, so the last `FAILED` task in the log is not the cause. Every
  test report then shows green; rerun the job (2026-12-02, `:spotlessKotlin`).
- **Locale:** CI has a UTF-8 locale, the sandbox's default is not: tests with Unicode file names (`LspUrisTest`) skip
  those cases there, and a mutation run reports their survivors (`LspUris`). Run them with `LC_ALL=C.UTF-8`.
- **Page before layout:** a WebView loads its page without a scene pulse, so on a runner a small page can be ready
  while the view still has width 0 and no skin: a split that sizes a panel on its first layout then overrides a
  divider the test set, and a click at a point of the page hits nothing (`EpubFileViewUiTest`, 2026-12-11, contents
  toggle; also "a click on text marks the sentence", seen three times before). A test that clicks, measures or moves
  dividers waits for the page and for the view's layout (`webView.width > 0`). Reproduce by putting the view into the
  scene from a `PauseTransition` a second later than the test's `open` does.

## Running and screenshotting the real app (headless Linux sandbox)
A sandbox started from `sbxenv.yaml` (`sbx env run`) has JDK 25 and the packages these scripts need preinstalled by the
kit in `.sbx-kit/` (ADR 0169); in other sandboxes the scripts install the display packages and openbox with
`sudo apt-get` on first use.
```bash
.claude/scripts/run-app.sh <folder>                 # dark theme on display :107 (outside the gate's :99-:106); prints pid=, display=, home=, log=
.claude/scripts/run-app.sh --theme light --display 108 <folder>
.claude/scripts/run-app.sh --setting python.ty.path=/path/to/ty <folder>   # extra settings.properties lines
DISPLAY=:107 import -window root <scratchpad>/shot.png   # screenshot, then look at it with Read
DISPLAY=:107 xdotool key ctrl+o                      # drive the UI
.claude/scripts/run-app.sh --stop <pid>
```
- The script builds `:ide:bootJar` when the sources are newer, sets up the display (`setup-display.sh`) and openbox,
  and starts the app with a throwaway `user.home` holding only the theme: settings, projects and scratches start
  empty, git and shells still use the real `HOME`. A folder with a build tool therefore asks "Trust Folder?" on
  every start: answer it with `xdotool` (or check the dialog itself).
- Check UI work in the dark theme (the default); add `--theme light` when theme CSS or colours changed.
- Pass the project folder as an argument instead of driving the GTK folder chooser, which opens in its "Recent" view.
  Files in the explorer open with a double-click (`xdotool mousemove X Y click --repeat 2 1`).
- Without a window manager, dialogs get no keyboard focus and popups close at once; the script starts openbox. If a
  dialog still has no focus: `xdotool windowfocus <id>` (id from `xdotool search --name '<title>'`).
- openbox binds Ctrl+Alt+Left/Right (and other Ctrl+Alt arrows) to desktop switching, so those keys never reach the
  app on this display (Back/Forward of the Navigate menu): use the menu, or a UI test, to check them.
- `xdotool key F2` (and other function keys) arrives with Alt held on this display's keymap (`xev` shows `Alt_L`,
  state `0x8`), so a view that ignores keys with Alt never sees it. Check such keys with a UI test instead.
- `setup-display.sh` only reports a display as running if it answers (`xdpyinfo`, with a timeout). One that does not
  (Xvfb gone with its `/tmp/.X99-lock` and `/tmp/.X11-unix/X99` left over, or hung) is stopped, cleaned up and started
  again, so rerunning the script is the fix whenever UI tests fail with "Unable to open DISPLAY".
- The sandbox's `xclip`/`xsel` are shims for the host clipboard, not the X clipboard: to see what the app copied,
  paste it into an editor tab of the app. Never write with them (it lands on the user's clipboard). To put an image
  (or other content) on the X clipboard, run a small JavaFX program on the app's display that sets it and stays alive
  (`--module-path` with the `javafx-base`/`javafx-graphics` linux jars from `~/.gradle/caches`; the sandbox JDK is
  headless, so AWT's clipboard is not available). Start it with `DISPLAY` already set (else it fails with "Unable to
  open DISPLAY" and the clipboard stays empty), and stop it by its pid (`$!`): a `pkill -f`/`pgrep -f` pattern that
  appears in your own command line matches and kills your own shell (a `[S]etClip` bracket keeps it from matching).
- The sandbox JDK is headless (no `libawt_xawt`), and the app runs with `.headless(false)`: anything that touches
  `BufferedImage`/`ImageIO` (pasted images, SVG → PNG) fails with an `UnsatisfiedLinkError` while `DISPLAY` is set.
  `run-app.sh` passes `-Djava.awt.headless=true` itself when the JDK has no `libawt_xawt` (for a hand-started app:
  `JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTIONS -Djava.awt.headless=true"`; Spring keeps a value that is already set). PDF
  pages and PlantUML diagrams render through `BufferedImage` too, so the PDF viewer and the PlantUML previews need it
  as well (without it a PlantUML preview shows "PlantUML cannot
  start", [ADR 0193](adr/0193-plantuml-engine.md)). The PDF tests set `pdfbox.fontcache` (module `pdf`'s test task) so
  that PDFBox keeps its font cache in `build/`, not in the home folder ([ADR 0192](adr/0192-pdf-viewer.md)).
- Never claim the UI was verified unless you actually ran it.
- **Secrets leaving memory** (features that wipe plaintext or passwords, ADR 0162): tests can only check our own
  fields; check the running app. Type marker strings, do what should wipe them (e.g. Lock), then
  `jcmd <pid> GC.run` twice and `jcmd <pid> GC.heap_dump <file>` (live objects only) and count the markers as Latin-1
  (`grep -a -c`) and UTF-16. A hit is still referenced: trace its referrers with an HPROF parser (an `explorer` can
  write one in Python). Found this way: a node kept across Lock holds the old subtree through its render peer's
  `parent`; `PasswordField.clear()` keeps the bytes (overwrite with an ASCII filler first: a non-Latin-1 one makes the
  builder switch arrays); jsoup's thread-local pools keep parsed text. Delete the dumps afterwards.
