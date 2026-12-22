# 0218. Python tests through pytest

- Status: accepted; amends [0217](0217-test-runs-and-rust-tests.md) (a run's results may come from a report file;
  started and crashed tests, durations, given tree paths, a failed build's headline); see
  [0151](0151-workspace-folders-per-project.md), [0087](0087-commands-in-an-interactive-login-shell.md),
  [0089](0089-running-shell-scripts.md)
- Date: 2026-12-22

## Context
Python has code intelligence through ty, but nothing in Thoreau runs a Python test. The Tests tab and its engine
(`test-runs`, [ADR 0217](0217-test-runs-and-rust-tests.md)) are generic, yet were built on what libtest prints: one
result line per ended test, read from the terminal. pytest gives more (a test's start, its duration, its class and
parameters as separate values) and its terminal output is a poor source: its look depends on options and plugins
(`-q`, `-s`, pytest-sugar, xdist), and a test's own prints stand between the result lines.

## Decision
### What the engine gained (module `test-runs`)
Every addition has a default; Rust's parser and requests are unchanged, and so is what a Rust run shows.

- **A report file.** A `TestRunRequest` may name an environment variable (`reportVariable`). Each run, also a rerun,
  then gets a new empty file in a folder of its own in the temp folder (`sluide-tests-…`; both for the user only),
  created before the process starts, and the variable holds its absolute path. Its lines go to
  `TestOutputParser.report(line)`, never into the log. The engine knows nothing of their format.
- **Why not marker lines in the terminal** (events printed between the output and filtered out of it): a test's print
  without a line break, a `\r`, or two processes writing at once garble them; pytest captures file descriptors while a
  test runs; a test could print a marker; and output lines are cut at 64 Ki characters. Nor a pipe or a socket: a
  file needs no reader to be ready, keeps what was written when the process dies, and any language can append to one.
- **Reading.** `ReportFile` reads what was appended on a thread of its own ("Test run report", only for a run with a
  report), every 50 ms by offset; not the file watcher, which on macOS polls every 2 s. The bytes are cut at line breaks
  and decoded as UTF-8 a line at a time (`ReportLines`), so a character split between two reads stays whole. A line over
  16 MiB is skipped without being held; a last line without a line break is ignored (the process died writing it). The
  lines reach the JavaFX thread in batches, as output lines do (`LineBatches`, shared with `OutputPipe`).
- **What a test does to the file.** It is opened when it is created and read only through that handle: deleting it or
  putting something else in its place (a named pipe would block an open) neither blocks nor fails the run. A file cut
  shorter than it was read is read from its start again. One read goes up to the size the file had when it began, so a
  process left behind that writes on cannot keep the end waiting.
- **The end of a run:** the process ended → its output was read (at most 2 s more, ADR 0217) → the report was read to
  its end → `parser.ended(exitCode)` → the status. The folder is deleted before `ended`, with what a test left in it
  (links are not followed); also when the command could not start, and at once when the window closes, for every run
  that has not ended (also one stopped for the next), since the app may quit before their processes do. A report file
  that cannot be created ends the run as "Could not start: …".
- **Escape sequences** are dropped from every text of the events `report()` and `ended()` return (labels, details,
  outputs, messages, headlines), by the rule for output lines: failure messages are coloured, and a parser may keep them
  until the end. A `TestId` and a suite's key stay as they are, since the tool gets them back in a rerun. For Rust this
  changes nothing: its parser's texts come from output lines, which were filtered before it read them.
- **Started tests.** `TestStarted(id)` adds the test as running, not counted. For a running test it changes nothing
  (rerun plugins announce each try); a test that ended runs again: its result leaves the counts and the failed tests,
  its output stays and later output is appended.
  Tools that report only ended tests (libtest) need not send it.
- **Tests still running at the end** were stopped if the run was (Stopped, not counted); otherwise the process died in
  them (`os._exit`, a segfault): they are crashed, with the detail "crashed", count as failed, are among the failed
  tests (Rerun Failed runs them) and fail the run, also with exit code 0.
- **A module's status** is failed when a test below failed or crashed, else running while one runs, else stopped when
  one was stopped, else as before.
- **Paths.** `TestStarted` and `TestFinished` may carry the labels of the tree below the suite, the test's own last; the
  others become module nodes. So a parameter case `[1::2]` is not split at its `::`, and the cases of a test stand under
  a node with the test's name, also beside a test of that name. Without a path a name is split as before. The place a
  test got first stays; two tests with the same path get a row each.
- **Durations.** `TestFinished` may carry one; the tree shows it dimmed after the name and before the detail: "0.42 s"
  below 10 s, then as the run's time, nothing below 0.01 s.
- **Headline.** `BuildFailed` has a `headline` ("Build failed" by default), shown as the run's status, with the counts
  and the time when tests ran all the same: "Collection failed · 3 passed · 1.2 s" (with xdist the intact files still
  run).

### Python
Decided with the user.

- **pytest only**, which also runs `unittest.TestCase` classes. No fallback to `unittest`, no runner setting.
- **The project's virtual environment** gives the python, the one ty uses ([ADR
  0151](0151-workspace-folders-per-project.md)). Never `uv run`: a run neither syncs nor downloads.
- **A runner script bundled with Thoreau** calls pytest with a small plugin that writes the report file; the text output
  is only the log. The script, not `-m pytest -p plugin` with `PYTHONPATH`, which the login shell's start files may
  overwrite.
- **A folder of both languages** (in a Cargo package and a Python project) has one explorer item per language, "Run
  Rust Tests" and "Run Python Tests"; a folder of one has "Run Tests".
- **▶ come from Thoreau's own scan** of the editor's text by the project's pytest naming rules, not from ty: they show
  at once, without ty and with unsaved changes.

#### Which project, python and folder
- **The interpreter's project** is the one of [ADR 0151](0151-workspace-folders-per-project.md) (nearest `uv.lock` or
  virtual environment), else the folder that lacks an environment (`pyproject.toml`). A path with neither runs with
  `python3` in the window folder, without a notice.
- **The working folder** is the nearest folder, up to that root, with a `pyproject.toml`, `setup.py` or `setup.cfg`, else
  the root: what `cd member && uv run pytest` does in a uv workspace.
- **pytest is looked for in files**, not by running anything, and never cached; so is the environment's python. Where
  the files cannot tell (system packages, no `site-packages` as CPython has it), it counts as there.
- **An offer lists nothing**: whether a folder gets "Run Tests" is told by file names on the FX thread; the launch looks
  properly, off it.
- **The install runs in the project root**, whose lock and environment the run uses.
- **A notice carries what to do**: its links hold the command, folder and tab name (the project by its path in the
  window folder, so that two projects of one name get a tab each). A notice whose own Retry or Use python3 led to a
  script's terminal is removed, and only that one (`TestRuns.noticeRemover`): a launch from elsewhere may leave the
  problem unsolved, as a terminal says nothing to the tab. "Use python3" is kept per project
  root in the window and dropped once the root has an environment that can run (a broken one does not count, else the
  link would do nothing).
- **Paths** given to the window are in the form it opened the project under (`WindowForm`, moved to `test-runs`); the
  parser gets the working folder's real path, and what pytest reports is mapped back.

### Python: the runner and its report
`runner.py` (module `python-tests`, resources) is written to `~/.sluide/cache/pytest-runner/<SHA-256 of its
content>/runner.py` when it is missing or differs (temp file and `ATOMIC_MOVE`, for two windows at once; readable by the
user only; old folders stay). `<python> runner.py <arguments>` sets `sys.path[0]` and `sys.argv[0]` as `python -m pytest`
does, takes `THOREAU_PYTEST_REPORT` out of the environment, calls `pytest.main(arguments, plugins=[reporter])` and maps
exit code 5 (no tests) to 0. Python 3.8+, pytest 7+, nothing but the standard library. A script and not `-p`, so
that nothing depends on `PYTHONPATH`.

- **Events**, one ASCII JSON object per line, each written with one `write` so a kill loses no finished line: `run`,
  `pytestMissing`, `session`, `collectionFailed`, `collectionSkipped`, `collected` (tests per file), `started`,
  `finished`, `interrupted`, `internalError`, `ended`. Names, parameter and file come as separate fields; a node id is
  relative to pytest's rootdir and not unique, so it only pairs `started` and `finished`. Recordings and
  `contracts.md`: `modules/python-tests/src/test/resources/pytest/`.
- **Caps.** The texts of one event hold at most 2 Mi UTF-16 units together (failures first, then the skip reason,
  subtests with the failed ones first, then captured output); a cut text keeps its end and says so, subtests that no
  longer fit are counted. A unit is at most 6 bytes of JSON (`\uXXXX`; a character outside the BMP is two units, 12
  bytes), so the texts of a line stay below 12 MiB and leave 4 MiB for the rest of the 16 MiB the engine reads. Ids and
  names are not cut: a rerun needs them.
- **The run's budget.** The cap per event does not bound a run: 1000 passing tests that print 1 MB each made a 1 GB
  report and 2 GB of heap. So the texts of all passed tests together hold 32 Mi units (they are rarely read), those of
  all other outcomes 128 Mi; past its budget a test keeps the last 4 Ki of its texts, with the line that says it was
  cut. The terminal's log keeps what it keeps (ADR 0217).
- **The reporter never changes the run.** A report that cannot be opened or written (a full disk, a size limit) does
  not end or fail it: after pytest ended the runner prints one line with the first error ("Thoreau: the test results
  could not be written: …"). A mistake while reporting becomes a `reporterError` event, and a finished test whose texts
  cannot be read is still reported with its outcome.
- **A report that is not whole.** `ended` is written when `pytest.main` returned. A report without it is whole all the
  same when `collected` named a file for every entry and each file has that many finished tests (a project may end the
  process with `os._exit` in `pytest_sessionfinish` or `pytest_unconfigure`); the exit code then decides as usual. Else
  the parser says "Results incomplete", with the counts that arrived, when the process exited with 0, or when pytest
  started (`run`) and no test arrived; else a smaller run would look passed. With another exit code, a report without
  even `run` is "pytest could not run", and one with tests is a crash as below. A stopped run stays "Stopped".
- **Names.** The groups around an item come from its parent's node id, below its test file's: classes, and the blocks
  of plugins that are no `Class` (pytest-describe's are `Module`s). The last part is the function's name and the case
  `callspec.id`; another plugin's item (YAML, doctest) keeps its whole name. xdist's controller has the node id only:
  a case is split off only when the id ends in `]`, and with `--dist loadgroup` the `@group` xdist up to 3.6 appends
  is taken off by xdist's own rule.
- **The restart's environment** is the one python was started with, copied before pytest, its plugins and the conftest
  files could change it, and `--rerun` is taken out of `sys.argv`: a test cannot tell the runner from
  `python -m pytest`.
- **Starting over.** With `--rerun` as its own first argument (never pytest's), for a rerun of failed tests: a node id
  that exists no more makes pytest run nothing (`collected` without files, exit 4, or 5 under some pytest-xdist; without
  xdist a 5 means that the project deselected them, and nothing starts over, but under xdist the two cannot be told
  apart). The runner then says so in a line and replaces itself (`os.execve`, same python and flags, the first
  environment) with the ids without their cases, then with the files alone, then gives up with pytest's exit code. The
  parser forgets everything at a new `run` event. Because of that it holds back the broken files of a try that collected
  nothing until the end.
- **A rerun of failed tests runs under the first run's config.** pytest picks its config and rootdir from what it is
  given, so the failed files alone may lead to a member's config: nothing is found, or another test runs green. The
  runner reports the config file, rootdir and confcutdir with `session`; they are kept beside `ReportedTests`, and the
  rerun passes `-c<file> --rootdir=<dir>`, nothing if the file is gone. After a run without a config it passes nothing,
  unless a folder from the rerun's files up to the rootdir holds a file pytest would take (or any `pyproject.toml`,
  pytest 8.1+) or a `setup.py`, which moves the rootdir and with it the `conftest.py` files that load; then `-c/dev/null
  --rootdir=<dir>` and the confcutdir, if there was one. Nothing either for a rootdir with a `$`, which pytest expands.
  The label does not show these options, and the restart keeps them.
  - **Why not always `/dev/null`:** it is not the same as no config. `config.inipath` is no longer `None`, and relative
    `-o` paths (`PYTEST_ADDOPTS="-o pythonpath=src"`) resolve against `/dev`, which fails the collection; without
    `--confcutdir`, `conftest.py` files above the project load too.
  - Before pytest 8.1 a member's bare `pyproject.toml` is no config to pytest, yet forces `/dev/null` here although
    both runs agree.
- **What the statuses are.** Failed: a failure or a failed subtest; "error in setup" / "error in teardown" name those
  phases. Skipped: ignored with its reason. xfail: ignored "xfail: reason". xpass: passed "xpass", strict: failed. A
  dead xdist worker's test: failed "worker crashed". Open tests after `pytest.exit()`: ignored "pytest.exit()"; else the
  engine's rule (stopped, or crashed). A file that cannot be collected: a crashed suite, its text in the log,
  "Collection failed". pytest missing: "pytest is not installed for <interpreter>". No test started, an exit code other
  than 0 and 5 and nothing else to say: "pytest could not run". A stopped run stays "Stopped": the engine ignores a
  failed build then.
- **Suites** start at a file's first test and end when the collected number of its tests has. Else the engine ends
  them with the run (`-x`, crash, stop; with xdist a file outside of rootdir has no count): it knows whether the run was
  stopped, so a file whose finished tests passed does not show as passed after Stop. A file of which only something
  could not be collected (a class, with `--continue-on-collection-errors` or xdist) stays crashed while its other tests
  pass.
- **Limits.** Two files outside of rootdir with a test of the same name, both running at once under xdist, share a node
  id: their ends may be swapped. A test that writes into the report file can show what it likes; the parser only has to
  survive it. Under xdist an item of another plugin with `::` in its name is split there, and one that ends in `]` is
  taken for a case; a rerun that does not find such an item runs its file.

#### Python: the editor
- **When the text is scanned:** when the editor attaches, 300 ms after the last change, after a save and when the file
  moves; off the FX thread, and an answer that a newer scan overtook is dropped. What shows stays by line until the
  answer. A save counts because whether a file offers anything is told by the files on disk (a file that was gone
  meanwhile comes back without a change of its text) and the pytest config may have changed.
- **The script's ▶ in any runnable file** (`.py`, `.pyw`) of the project folder, outside virtual environments and
  library code, whether pytest collects it or not; tests and classes only in a file pytest collects.
- **One scan thread per window** for all its editors, ended with the window's contribution.
- **No language server:** the editor extension takes every runnable Python file, so the ▶ show without ty.

## Consequences
- A language whose tool can write a file gets exact results whatever its tests print; the log stays what the user would
  see in a terminal.
- Report lines and output lines come through two channels: their order relative to each other is not defined. A parser
  must not rely on a line of one being seen before a line of the other; only `ended` comes after all of both.
- A run with a report costs one more platform thread and a look at the file every 50 ms.
- A process left behind writes into a deleted file; what it reports after the run ended is lost, as its output is.
- A killed Thoreau leaves the folder of a running run in the temp folder.
