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
Decided with the user; the details follow with the packages that build them.

- **pytest only**, which also runs `unittest.TestCase` classes. No fallback to `unittest`, no runner setting.
- **The project's virtual environment** gives the python, the one ty uses ([ADR
  0151](0151-workspace-folders-per-project.md)). Never `uv run`: a run neither syncs nor downloads.
- **A runner script bundled with Thoreau** calls pytest with a small plugin that writes the report file; the text output
  is only the log. The script, not `-m pytest -p plugin` with `PYTHONPATH`, which the login shell's start files may
  overwrite.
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
- **A notice carries what to do**: its links hold the command, folder and tab name. "Use python3" is kept per project
  root in the window and dropped once the root has an environment that can run (a broken one does not count, else the
  link would do nothing).
- **Paths** given to the window are in the form it opened the project under (`WindowForm`, moved to `test-runs`); the
  parser gets the working folder's real path, and what pytest reports is mapped back.

## Consequences
- A language whose tool can write a file gets exact results whatever its tests print; the log stays what the user would
  see in a terminal.
- Report lines and output lines come through two channels: their order relative to each other is not defined. A parser
  must not rely on a line of one being seen before a line of the other; only `ended` comes after all of both.
- A run with a report costs one more platform thread and a look at the file every 50 ms.
- A process left behind writes into a deleted file; what it reports after the run ended is lost, as its output is.
- A killed Thoreau leaves the folder of a running run in the temp folder.
