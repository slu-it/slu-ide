# Tests: left for later

Left out of the Tests tab and the Rust and Python test runs ([ADR 0217](../adr/0217-test-runs-and-rust-tests.md),
[ADR 0218](../adr/0218-python-tests-through-pytest.md)), not built.

- **Cargo view's Test actions:** the Cargo view's Test entries run `cargo test` in the run pane's terminal; they could
  run in the Tests tab instead, with the tree and rerun failed.
- **Per-test durations for Rust:** the tree shows a duration when the tool gives one (ADR 0218), but libtest prints times only with `--format json`, which needs nightly or `RUSTC_BOOTSTRAP`
  (`-Z unstable-options`); the plain output gives the run's total only.
- **Result marks in the gutter:** the ▶ of a test that passed or failed in the last run could show that (a green or
  red mark); it needs the run's results mapped back to the runnables' lines, which move with edits.
- **A rerun key:** a key binding for Rerun and Rerun Failed in the Tests tab or the editor.
- **Folders with several workspaces:** a folder that holds separate Cargo workspaces runs nothing today; it could run
  one after the other.
- **A bottom panel:** the Tests tab opens on the other side of the editor area; a panel below the editors would keep
  both sides for code.
- **Other languages:** JUnit and others need their own `TestOutputParser` and requests; the engine and the tab are
  generic.
- **Python:** several projects under one folder (as for Rust workspaces above), `unittest` without pytest, `uv run`, a
  setting for the interpreter, Django's `manage.py test`, doctests, notebooks and a coverage display
  ([ADR 0218](../adr/0218-python-tests-through-pytest.md)).
- **A shared launcher:** `RustTestLauncher` and `PythonTestLauncher` do the same with their launches (run, terminal
  after the unsaved question, notice with its links); one in `test-runs` could serve both.
- **Debugging:** running a test under a debugger.
- **An arguments field:** extra arguments for a run (features, environment, test binary flags).
