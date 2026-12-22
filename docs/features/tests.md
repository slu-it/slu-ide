# Tests

Test runs show their results in the **Tests** tab: one per window, reused by every run, for any language that feeds it.
Decisions: [ADR 0217](../adr/0217-test-runs-and-rust-tests.md), [ADR 0218](../adr/0218-python-tests-through-pytest.md);
the keys: [keyboard-shortcuts.md](keyboard-shortcuts.md#tests-tab).

## Entry points
- Rust: the ▶ in a Rust editor's gutter, the editor's context menu ("Run Test …", **Run Tests in File**) and the
  explorer's menu, **Run Tests**, on a `.rs` file in a Cargo package and on a folder that is or lies inside one (shown
  only there, never disabled) — see [rust.md](rust.md#running-tests). A run from the explorer opens the tab on the
  right; one from an editor opens it on the other side of that editor's tab; a notice (no cargo, untrusted folder) opens
  it the same way. With no tab open at all, the tab opens on the left, the only side.
- Python: the ▶ in a Python editor's gutter and the editor's context menu ("Run Test …", "Run Tests in Class …",
  **Run Tests in File**, "Run main.py") — see [python.md](python.md#running-from-the-editor). The tab opens on the
  other side of that editor's tab; "Run main.py" runs in a terminal tab instead.
- Python, from the explorer: **Run Tests** on a test file and on a folder of a Python project — see
  [python.md](python.md#running-tests). A folder where Rust and Python tests both apply has **Run Rust Tests** and
  **Run Python Tests**.
- There is no menu entry that opens the tab: a run opens it.

## The tab
- An editor tab titled "Tests" with a test tube. A run opens it on the other side of the editor area from the source
  it came from (the right side when the run came from the explorer or from the left side), or selects it where the user
  put it when it is open. Opening it never takes the keyboard focus, and the side the keys act on stays the same.
- Before the first run it says "No test run yet." (not under a notice).
- Shortcut+W closes it and discards the results. While a run goes, closing asks first ("Tests are still running.",
  Cancel keeps the tab and the run); closing then stops the run. Nothing is kept after a restart.

## Toolbar
- **Rerun** (the last run again), **Rerun Failed** (only the tests that failed in the run shown; greyed out without
  failed tests or when the language cannot), **Stop** (greyed out while nothing runs), then **Hide Passed**.
- On the right, the status: "Running… 12 passed, 1 failed" while it runs, "12 passed, 1 failed, 2 ignored · 4.2 s"
  once it ended (a failed run without failed tests adds its exit code), "No tests · 0.3 s", "Build failed" (or what else
  failed before the tests, with the counts when some ran: "Collection failed · 3 passed · 1.2 s"), "Stopped",
  "Could not start: …". It has a fixed width; a longer text is cut, the whole text is in its tooltip.
- The buttons take no keyboard focus.

## Results
- A tree: the run (its command and status) › the suites (the tool's own names: `unittests src/lib.rs`,
  `tests/api.rs`, `Doc-tests demo`) › modules › tests. Icons show running, passed (green), failed (red), ignored, a
  crashed suite and a stopped one. A test's detail (a benchmark's result, an ignore reason) follows its name, dimmed.
- When the tool reports it (Rust's does not), a test shows as running from its start on, and once it ended how long it
  took, dimmed between its name and its detail: "0.42 s" (nothing below 0.01 s). A module shows running while a test
  in it runs, unless one failed already.
- A test that was running when the test process died shows as crashed: it counts as failed, and Rerun Failed runs it
  again. One that was running when the run was stopped shows as stopped and is not counted.
- The tree grows while the run goes. The run row is expanded, and so is the only suite of a run; with more suites they
  stay collapsed. A failed or crashed test opens the rows above it, and so does a suite that crashed.
- **Hide Passed** hides passed tests and the suites and modules that hold nothing else; failed, ignored and running
  tests (these until they pass), and a failed or crashed suite, always show. It applies to the next runs too,
  until it is turned off.
- Enter or a double-click on a test opens its source; nothing happens on the run, a suite or a module. The tree keeps
  the arrow keys and Enter while it has the focus.

- Python runs group a test's parameter cases under the test, name a failed fixture "error in setup" or "error in
  teardown", show xfail (ignored) and xpass, and have statuses of their own ("Collection failed", "pytest could not
  run", "Results incomplete", "pytest is not installed for …"); what Rerun Failed does when a test no longer exists:
  [python.md](python.md#running-tests).

## Output
- Beside the tree: the selected test's own output (what it printed and its panic message), "No output." for a test
  without any; the run or a suite selected: the whole output of the run (build errors included), which follows new
  lines while it is scrolled to its end. Scrolling up (wheel, Up, Page Up, Home) or dragging the scroll bar stops
  following at once; scrolling back to the end starts it again. Selecting another suite or the run row keeps the
  output where it is scrolled to. It keeps the last 50 000 lines.
- Monospaced, read-only; text can be selected and copied (Shortcut+C); the selection stays while new lines come.
- `path:line` and `path:line:column` (`demo/src/lib.rs:38:9`) are links when the language finds the file: underlined,
  with a hand cursor; a click opens the file at that line and focuses its editor. Other places stay plain text.

## Notices
- When nothing can run, the tab opens with a notice above the results and a button per action, e.g. "Cargo is off
  until the folder is trusted." with **Review…**, or "No cargo found." with **Install Rust…** and **Retry**. The next
  run or notice replaces it; a run that goes on is not touched. A Python script's notice also goes when one of its own
  links led to the script's terminal ([python.md](python.md#running-tests)).
