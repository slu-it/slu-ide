# Python: ty and tests

**Module:** `modules/editors/python-editor` (package `dev.sluide.editors.python`: `PythonFileViewer`, `TySpec`, `TyTool` with the pin and the smoke-test
arguments, and `TyInstaller`, `TyUpdates`, `PythonSettings` over the shared server-tool layer of `modules/server-tools`;
the page in the `dev.sluide.editors.python.settings` package); decisions in [ADR 0144](../adr/0144-python-via-ty.md) and
[ADR 0159](../adr/0159-shared-server-tool-layer.md)

Python code intelligence comes from the language server [ty](https://github.com/astral-sh/ty) (Astral), run through
the language-server client of [ADR 0142](../adr/0142-language-server-foundation.md) for files ending in `.py`, `.pyi`
and `.pyw` inside the project folder. ty runs no program of the project, so it needs no trust question. Thoreau downloads it
only on a click; the editor features are described in [code-intelligence.md](code-intelligence.md). Files of virtual environments, site-packages, the standard library and
ty's typeshed stubs open read-only ([library-code.md](library-code.md)).

## Projects and virtual environments
Every Python project is a workspace folder of ty ([ADR 0151](../adr/0151-workspace-folders-per-project.md), logic in
`PythonProjects` of the module `python-common`): the nearest folder from the file up to the window folder (never above it) that holds a `uv.lock` or
a virtual environment (a child folder with a `pyvenv.cfg`; `.venv` first, then the others by name). Members of a uv
workspace have only a `pyproject.toml` and so belong to the workspace root. Each project's virtual environment is passed to ty as
the interpreter (so an inherited `VIRTUAL_ENV` does not win). A file without a project root
("native") is served by the window folder with the default Python (`VIRTUAL_ENV`, Conda, else `python3` on the PATH).
- **Refresh:** the `site-packages` of each project's virtual environment are watched, so ty picks up `uv sync` and
  `pip install` without a restart; a new `uv.lock`, `pyproject.toml` or virtual environment re-resolves the open files.
- **Status line** below the text of an editor: `Python project: <rel> · <venv> · Python 3.12`, `Python project: <rel> ·
  no virtual environment`, or `No Python project · default Python`; a click reveals the project folder in the explorer
  ([code-intelligence.md](code-intelligence.md)).
- **Missing virtual environment:** a banner with **Run uv sync** (a terminal tab in the project folder) when a project
  root has no virtual environment, or a native file lies below a `pyproject.toml` (without `uv.lock` or virtual
  environment); the terminal opens in that `pyproject.toml` folder, which becomes a project root after `uv sync`. It
  disappears once the environment exists ([code-intelligence.md](code-intelligence.md)).

## Running tests
Tests run with pytest ([ADR 0218](../adr/0218-python-tests-through-pytest.md)), which also runs `unittest.TestCase`
classes; results show in the Tests tab ([tests.md](tests.md)). The launches are in the module `python-tests`
(`PythonTests`, `PythonTestLauncher`), called by the editor's ▶ and menu items
([Running from the editor](#running-from-the-editor)) and by the explorer. In the explorer's menu, **Run Tests** is on a
test file and on a folder of a Python project; in a folder that is also in a Cargo package or workspace the items are
**Run Rust Tests** and **Run Python Tests** ([file-explorer.md](file-explorer.md)). Where the Tests tab opens:
[tests.md](tests.md#the-tab).

**What runs:** a test file (one that matches the project's `python_files`), a folder that is or lies in a Python
project, one test or test class of a file (all its parameter cases), or the file as a script (its
`if __name__ == "__main__":` block). Tests are offered only inside the project folder, never in a virtual environment,
library code, a hidden folder, `node_modules` or `__pycache__`; a script may also run from a hidden folder and may be a
`.pyw` file.

**Which python:** that of the project's virtual environment (`<venv>/bin/python`), the one ty uses (see above); never
`uv run`, so a run neither syncs nor downloads. A file with no Python project runs with the login shell's `python3`,
without a notice. **Which folder:** the nearest folder from the file up to the project root with a `pyproject.toml`,
`setup.py` or `setup.cfg`, else the root, so that a uv workspace member runs in its own folder with the workspace's
environment; without a project, the project folder. Arguments are relative to that folder; a run of the folder itself
passes none, so that pytest's `testpaths` count.

A script runs as `<python> <file>` in a terminal tab "Run <path in the project folder>", used again by the next run;
before it, unsaved files under the working folder are asked about (Save and Run, Run Saved Version, Cancel), as before
a test run.

**Notices** in the Tests tab, when nothing can run:
- "No virtual environment for <project>." with **Run uv sync** (terminal tab "uv sync (<path of the project in the
  project folder>)", so that `a/api` and `b/api` have a tab each; the folder's name for the project folder), **Retry**
  and **Use python3** (the login shell's, for this project until the window closes or the project has an environment).
  Run uv sync is offered only where the root has a `pyproject.toml`.
- "The virtual environment .venv has no python." (its link leads nowhere, or it is not executable), same links.
- "pytest is not installed in .venv." with **Retry** and the install that fits, in a terminal tab "Install pytest
  (<root's path, as above>)", run in the project root (`uv add` in a nested folder would make it a project of its own):
  **Run uv add --dev pytest** where the root has a `uv.lock`, else **Run pip install pytest** where the environment has
  pip, else **Run uv pip install pytest** (an environment made by uv has no pip). Only tests need pytest; it is looked
  up in the environment's `site-packages`, and an environment that sees the system's packages
  (`include-system-site-packages`), or has no `site-packages` where CPython keeps it (PyPy), counts as having it.
  Nothing is remembered: Retry looks again.

A notice stays in the tab until the next run or notice. A script's notice also goes when its own **Use python3** or
**Retry** led to the script's terminal; a script started elsewhere, or Cancel in the question about unsaved files,
leaves it.

**What a run shows** in the Tests tab, beyond what [tests.md](tests.md#results) says of every run:
- the parameter cases of a test stand under a node with the test's name;
- a failed fixture, `setup_module` or `setUpModule` says "error in setup" or "error in teardown" (unittest's own `setUp`
  counts as the test); a failed subtest fails its test;
- a skipped test is ignored with its reason, an expected failure ignored "xfail: reason", one that passed all the same
  passed "xpass" (failed if it is strict);
- statuses: "Collection failed" (a file or class could not be collected: a crashed suite, the message in the output),
  "pytest could not run" (a bad option, a broken `conftest.py`), "Results incomplete" (the process ended without a
  whole report), "pytest is not installed for python3" (without an environment pytest cannot be looked for before).

**Rerun Failed** runs exactly the failed cases, with the settings of the first run. Where that command line would pass
100 KB, the tests run without their cases, past that again, their files, and past even that, the original run is
repeated. When a test or case no longer exists, pytest would run nothing; the runner then says "Thoreau: not all of
these tests exist any more" and runs the tests without their cases, then all tests of their files. Links in the output
(`path:line`) open files of the project folder, relative to the working folder or absolute. A double-clicked test opens
at its current place in the file (a new scan), an inherited or vanished one at the line pytest reported.

**Limits:** a folder above several projects is not offered as one; a project that has only a `setup.py` or `setup.cfg`
(no `pyproject.toml`, `uv.lock` or environment) runs with `python3` in the project folder, and its folders get no
"Run Tests". A project whose only sign is a virtual environment of another name than `.venv`, `venv` or `env` gets no
"Run Tests" on its folders (its test files keep theirs): the offer looks for names and lists nothing. In a window
opened on a uv workspace member whose lock lies above the window, **Run uv sync** puts the environment above the window,
where it is not looked for, so only **Use python3** leads on.
- A `[` in the name of a file or folder breaks the argument that selects it (pytest 9 then collects nothing).
- pytest 7.0 cannot select parameter cases whose id holds `::`.
- What a test prints under `-s` (no capture) reaches the run's output only, not the test's.
- **Rerun** repeats the command as it was: after **Use python3** and then a new environment, start the run anew.
- **Use python3** stays until the window closes or the project has an environment.
- In a project opened over a link, a pytest config above the project is searched from the link's path by the ▶ and from
  the real path by pytest, so the two may differ.
- A double-clicked test and the links go by the saved file.

## Running from the editor
Module `modules/python-tests` (package `dev.sluide.pythontests.editor`,
[ADR 0218](../adr/0218-python-tests-through-pytest.md)). Every `.py` and `.pyw` editor gets it, with or without ty.
- **▶ in the gutter** on a test or test class of a test file (the project's `python_files`), and on the
  `if __name__ == "__main__":` line of any script. Files in virtual environments, libraries and outside the window
  folder get none; in a hidden folder, `node_modules` or `__pycache__` only the script's ▶ shows.
- **Context menu:** "Run Test test_add" and "Run Tests in Class TestCart" for the test and the class around the line
  (decorators included), **Run Tests in File** in a test file, and "Run main.py" if the file has a main block,
  whatever the line.
- **Freshness:** the ▶ come from Thoreau's own scan of the editor's text, unsaved changes included: when the file is
  opened, 300 ms after the last change, after a save and when it is renamed or moved. Until the next scan answers, the
  ▶ and the lines the menu goes by stay where they were. An edited pytest config counts from the next scan of an open
  file, at the latest after its next save. A scan that fails keeps the ▶ as they were; only the first failure of an
  editor is logged.
- **Limits of the scan**, which reads one file's text without running it:
  - a class that is a `TestCase` only through a base class of another file, whose name does not end in `TestCase`, is
    not recognised as one;
  - a `TestCase` imported into a test file runs with that file but has no ▶ there;
  - a test class with a base such as `dict` or `list`, or an imported class with its own constructor, gets a ▶
    although pytest does not collect it;
  - definitions in every branch of an `if` count (of one name the last), so one that Python never makes gets a ▶ too;
  - a main block below an unclosed bracket is not found;
  - a config with more than 100 patterns in a list, more than 500 characters of class or function patterns, or a
    file pattern over 1000 characters counts as broken: pytest's defaults apply.

## Settings → Languages → Python
- **Status line:** "Installed: ty 0.0.99", "Installed: ty 0.1.0 (this Thoreau was tested with 0.0.99)",
  "Not installed (14 MB download)", "Downloading 42 %", "Unpacking and checking ty…", "Failed: …" (the whole message in
  the tooltip), or "No ty build for this platform".
- **Install** downloads the version this Thoreau was tested with (the pin), checks its size and sha256, unpacks it into
  `~/.sluide/tools/ty/<version>/`, checks that it runs (`ty version`, then one `initialize` answer of `ty server`) and
  only then switches to it. While it runs the button reads **Cancel**. Disabled once ty is installed or when Thoreau has
  no build for the platform (Thoreau's builds: Linux x64 and aarch64, macOS on Apple silicon).
- **Check for Updates** asks GitHub once for ty's latest release (nothing is fetched in the background). The line below
  says "ty 0.0.99 is up to date.", "ty 0.1.2 is available, newer than tested with this Thoreau." with a **Release
  Notes** link (opens the system browser) and **Update**, "ty 0.1.2 is available, but not for this platform.", or why
  the check failed (no connection, GitHub's limit for requests without sign-in, another HTTP status). **Update**
  installs that version like Install, with the size and checksum GitHub lists (or switches back to it without a
  download if it is the kept previous version); the line clears once another version is installed.
- **Install <pin> (tested with this Thoreau)** appears when Thoreau's download is in use and the installed version is
  older than the one this Thoreau was tested with (after an update of Thoreau). It installs that version; the old one
  is kept for Roll Back. Nothing is installed without the click, and it does not appear for a custom path or when the
  installed version is newer (an update the user chose).
- **Roll Back to <version>** (only when a previous version is kept) switches back to the version before the last
  install. One previous version is kept; older ones are deleted after each switch.
- **Delete…** asks first (dialog "Delete ty": "Delete ty 0.1.2 and ty 0.0.99? The files in ~/.sluide/tools/ty are
  removed permanently…", Cancel is the default and focused), then deletes every downloaded version.
- These buttons act at once. An install, update, rollback or delete tells the language-server sessions
  (`ServerInstaller.onCommandChanged`), so running servers can restart with the new executable.
- **ty executable:** "Thoreau's download" or "Custom path" with a field and **Browse…**. A custom path must be the
  absolute path of an executable file; a hint below the field says when it is not ("Use an absolute path.", "… is
  not an executable file"). It is stored on OK or Apply (`python.ty.path` in `~/.sluide/settings.properties`, empty
  for Thoreau's download), wins over the download while it is set, and changing it tells the sessions as well. A custom ty that is not executable leaves Python without a
  server (the language server's state says why). A custom path that points into a project (such as `.venv/bin/ty`)
  runs in every window on open without a trust question and changes with that project's files: it is the user's choice.

## Files and network
- `~/.sluide/tools/ty/`: one folder per installed version, the pointers `current` and `previous` (ADR 0143).
- Hosts: `api.github.com` (Check for Updates), `github.com` and `release-assets.githubusercontent.com` (downloads).
- Pin, checksums and how to bump them: [external-artifacts.md](../external-artifacts.md), section "ty".
