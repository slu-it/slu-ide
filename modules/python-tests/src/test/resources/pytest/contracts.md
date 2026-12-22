# Contracts of runner.py's report file

The recordings it cites are the measurement's whole set; only those the tests use are committed beside it.

A reading aid; the recordings are the source of truth. `f:n` = `recordings/f.jsonl` line n. Every line is one ASCII JSON object ending in `\n`
(non-ASCII text as `\uXXXX`). Order and counts are for pytest 9.2.0; other versions where named.

## Events and their fields (all fields always present; `null` where said)
| event | fields | when |
|---|---|---|
| `run` | `version` (1), `python`, `pytest`, `folder` (working folder, links resolved) | first, before pytest reads any config (basic:1) |
| `pytestMissing` | `python`, `executable` | instead of everything else (pytest-missing:1), exit 1 |
| `session` | `rootdir`, `inifile` (null: no config file), `confcutdir` (null: none or unknown); the recordings were made before the last two | after config and conftest loaded (basic:2) |
| `collectionFailed` | `id`, `file`, `text` | per broken file, before `collected` (collect:3-4) |
| `collectionSkipped` | `id`, `file`, `text` (reason) | per module-level skip, before `collected` (modskip:3-4) |
| `collected` | `files`: list of `file` (null: unknown, only xdist), `tests` | once, before the first `started`, after deselection (basic:3) |
| `started` | `id`, `file`, `names` (classes, then the function), `param` (null: not parametrized; "" is a real id), `definedIn`, `line` (0-based, in `definedIn`; null possible) | basic:4 |
| `finished` | `id`, `outcome` (passed, failed, skipped, xfailed, xpassed, crashed), `reason` (null unless skipped, xfailed, xpassed), `duration` (s, setup + call + teardown), `failures` (list of `phase` setup/call/teardown/crash, `text`), `subtests` (list of `label`, `outcome`, `text`, `output`), `output` (list of `title`, `text`) | basic:5 |
| `interrupted` | `type` (KeyboardInterrupt, Interrupted, Exit), `text` | slow-SIGINT:7, collect:6, pytest-exit:5 |
| `internalError` | `text` | internal-error:4 |
| `ended` | `exitCode` (pytest's own, 5 not mapped) | last, when pytest.main returned (basic:24, none:4) |
| `reporterError` | `text` | a mistake in the plugin itself; in no recording |

## Normal run
- run, session, collected, then started/finished per test in turn, ended: basic:1-24 (10 tests, 1 of each pair).
- Without xdist never two tests open at once. The same with sugar (sugar:1-24) and `-s`, `-q`, `--capture=no` in addopts (addopts-s:1-22, addopts-q, addopts-capno).
- With `-s` / `--capture=no` a test's prints are only in the terminal; its log records still come (addopts-s:9 has one section, basic:11 has three).
- A test inherited from another file: `file` is the collecting file, `definedIn` and `line` the base's (basic:20, basic:22; unit:12, unit:34).
- `line` of a decorated function is its first decorator's (basic:14: 35, the `def` is on 37).

## Outcomes
- Skips: skips:5, 7, 9, 11, 13. xfail: skips:15, 17 (no reason: ""), 19, 25. xpass: skips:21. Strict xpass: failed, text `[XPASS(strict)] ...`: skips:23.
- Setup error: one failure, phase setup, no call: errors:5. Teardown error after a pass: phase teardown: errors:7. After a failure: two failures: errors:9. After a skip: failed: errors:11.
- `unittest` setUp errors have phase **call** (unit:39), setUpClass errors phase setup, once per test (unit:41, unit:43).
- Subtests (pytest 9): the parent is failed; `unittest.subTest` leaves `failures` empty, the texts are in `subtests` (unit:27); the `subtests` fixture adds a failure "contains 1 failed subtest" (unit:5).
- Subtests before 9: no `subtests` entries, the first failing subTest is the test's failure and ends it (unit-8.4:27, unit-7.0:27); the fixture is missing: setup error (unit-8.4:5).
- Unmarked async test: failed on 8.4 and 9.2 (async:9, async-8.4:9), skipped on 7.4 and 8.3 (async-7.4:9, async-py38:9).

## Collection
- Errors without xdist: no test runs, also of the good files; `collected` still comes and counts the good files; then `interrupted` type Interrupted, ended 2: collect:3-7. Never comes: started.
- Errors with xdist: the good files run, no `interrupted`, ended 1: xdist-collect:3-8.
- No tests: collected `[]`, ended 5, process exit 0: none:3-4.
- A missing file or node id: collected `[]`, ended 4, nothing runs, also when other arguments exist: missing-file:3-4, missing-node:3-4, missing-one-of-two:3-4. The message is only in the terminal (`ERROR: not found: ...`).
- conftest error, bad option or bad config: run, ended 4 only; no session, no collected: conftest-error:1-2, bad-option:1-2. The message is only in the terminal.

## Ends without an answer (what never arrives)
- `os._exit`, segfault, SIGKILL, SIGTERM, pytest-timeout's thread method: the running test's `started` is the last line; no finished, no interrupted, no ended: crash-exit:6, crash-segfault:6, killed:8, slow-SIGKILL:6, slow-SIGTERM:6, rerunfailures:8. All lines before it are complete.
- SIGINT: started without finished, then interrupted (KeyboardInterrupt) and ended 2: slow-SIGINT:6-8. `pytest.exit()`: the same with type Exit and the given code: pytest-exit:4-6.
- pytest itself broken by a test (closed its descriptors or sys.stdout): all tests get finished, but no `ended`: hostile-closerange:1-9, hostile:33.
- pytest installed but not importable: no report file line at all, a traceback in the terminal, exit 1: pytest-broken.jsonl is empty.
- `-x`: tests after the failure never start, so a file's count is not reached; no `interrupted` without xdist: stop-first:3 (3 tests), 4-8 (2 started).

## xdist (`-n 2`)
- `started` comes from the controller, with the same fields as without xdist (xdist:4); up to one test per worker is open, tests of different files interleave: xdist:9-12 (test_b starts while test_a is open), 18-21.
- A dead worker: its test gets finished `crashed` with a failure of phase `crash`, and the run goes on: xdist-crash-exit:4, 6, 8-10 (exit 1). Text: `worker 'gw1' crashed while running ...`; the test's prints are lost.
- `-x`: tests already under way still finish after the failure: xdist-stop-first:11-13; then interrupted "stopping after 1 failures" and ended 2 (14-15; without xdist exit 1 and no interrupted).
- SIGINT takes about 5 s to end (`all2.log`: 5.7 s); events as without xdist (xdist-SIGINT:4, 9, 10).

## Retries (pytest-rerunfailures)
- `started` comes again for each try without a finished between; one finished with the last result: rerunfailures:4-7.

## Paths
- `id` is relative to rootdir, not to the working folder: workspace-plain:2 (rootdir is the workspace), 4 (`plain/tests/...`); workspace-configured:4.
- A file outside of rootdir has the id `::test_x`, so ids are not unique across files: outside-rootdir:6. With xdist its `collected` file is null: outside-rootdir-xdist:3; `started` has the file (4).
- Working folder reached over a link, relative argument: every path has the link resolved: link-relative:1-4. Absolute argument over the link: `rootdir`, `file` keep the link, `folder` does not, tracebacks say `../link/...`: link-absolute:1-5; on 7.0 `definedIn` is resolved too: link-absolute-7.0:4.
- Tracebacks are relative to the working folder; absolute after a test changed the folder: hostile:17.
