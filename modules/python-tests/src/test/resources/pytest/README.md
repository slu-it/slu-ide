# Recordings of runner.py

A selection of the recordings made while measuring pytest (ADR 0218); `contracts.md` reads them. `<case>.jsonl` holds the
report lines. No suffix: pytest 9.2.0 on Python 3.13.5; `-8.4`, `-7.0`: that pytest on Python 3.13.5; `-py38`: pytest
8.3.5 on Python 3.8.20. Each run: the user's login shell in a pseudo terminal, with a prototype of runner.py whose report
format the committed one keeps. Placeholders: PROJECT (the working folder), VENV (the run's virtual environment),
SCRATCH. "exit" is the shell's; `rerun-gone-case` and `collect-class*` were recorded with the committed runner.py.

| Case | Versions | Project | Command | Shell | Lines | End |
|---|---|---|---|---|---|---|
| basic | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `basic` | `VENV/bin/python SCRATCH/runner.py tests` | zsh | 24 | exit 1 |
| basic-py38 | pytest 8.3.5, Python 3.8.20, xdist 3.6.1, asyncio 0.24.0 | `basic` | `VENV/bin/python SCRATCH/runner.py tests` | zsh | 24 | exit 1 |
| basic-7.0 | pytest 7.0.0, Python 3.13.5, no plugins | `basic` | `VENV/bin/python SCRATCH/runner.py tests` | zsh | 24 | exit 1 |
| params | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `params` | `VENV/bin/python SCRATCH/runner.py` | zsh | 80 | exit 1 |
| unit | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `unit` | `VENV/bin/python SCRATCH/runner.py` | zsh | 44 | exit 1 |
| unit-8.4 | pytest 8.4.2, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `unit` | `VENV/bin/python SCRATCH/runner.py` | zsh | 44 | exit 1 |
| skips | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `skips` | `VENV/bin/python SCRATCH/runner.py` | zsh | 26 | exit 1 |
| errors | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `errors` | `VENV/bin/python SCRATCH/runner.py` | zsh | 16 | exit 1 |
| collect | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `collect` | `VENV/bin/python SCRATCH/runner.py` | zsh | 7 | exit 2 |
| modskip | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `modskip` | `VENV/bin/python SCRATCH/runner.py` | zsh | 8 | exit 0 |
| xdist | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `parallel` | `VENV/bin/python SCRATCH/runner.py -n 2` | zsh | 28 | exit 1 |
| xdist-collect | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `collect` | `VENV/bin/python SCRATCH/runner.py -n 2` | zsh | 8 | exit 1 |
| xdist-crash-exit | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `crash` | `VENV/bin/python SCRATCH/runner.py -n 2 test_exit.py` | zsh | 10 | exit 1 |
| xdist-stop-first | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `parallel` | `VENV/bin/python SCRATCH/runner.py -n 2 -x` | zsh | 15 | exit 2 |
| stop-first | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `stopfirst` | `VENV/bin/python SCRATCH/runner.py -x` | zsh | 8 | exit 1 |
| rerunfailures | pytest 9.2.0, Python 3.13.5, rerunfailures, timeout, cov, pyfakefs | `hostile` | `VENV/bin/python SCRATCH/runner.py test_rerun.py` | zsh | 8 | exit 1 |
| crash-exit | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `crash` | `VENV/bin/python SCRATCH/runner.py test_exit.py` | zsh | 6 | exit 3 |
| crash-segfault | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `crash` | `VENV/bin/python SCRATCH/runner.py test_segfault.py` | zsh | 6 | ended by signal 11 |
| slow-SIGINT | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `slow` | `VENV/bin/python SCRATCH/runner.py` | zsh | 8 | killed by SIGINT to the python process 0.3 s after test_slow started; exit 2 |
| slow-SIGTERM | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `slow` | `VENV/bin/python SCRATCH/runner.py` | zsh | 6 | killed by SIGTERM to the python process 0.3 s after test_slow started; ended by signal 15 |
| slow-SIGKILL | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `slow` | `VENV/bin/python SCRATCH/runner.py` | zsh | 6 | killed by SIGKILL to the python process 0.3 s after test_slow started; ended by signal 9 |
| killed | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `hostile` | `VENV/bin/python SCRATCH/runner.py test_killed.py` | zsh | 8 | ended by signal 9 |
| hostile-closerange | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `hostile` | `VENV/bin/python SCRATCH/runner.py test_closerange.py` | zsh | 9 | exit 1 |
| pytest-exit | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `exitcall` | `VENV/bin/python SCRATCH/runner.py` | zsh | 6 | exit 7 |
| pytest-missing | Python 3.13.5 without pytest | `basic` | `VENV/bin/python SCRATCH/runner.py` | zsh | 1 | exit 1 |
| pytest-broken | pytest 9.2.0 without its dependency iniconfig, Python 3.13.5 | `basic` | `VENV/bin/python SCRATCH/runner.py` | zsh | 0 | exit 1 |
| internal-error | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `internal` | `VENV/bin/python SCRATCH/runner.py` | zsh | 5 | exit 3 |
| conftest-error | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `conferr` | `VENV/bin/python SCRATCH/runner.py` | zsh | 2 | exit 4 |
| bad-option | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `badopt` | `VENV/bin/python SCRATCH/runner.py` | zsh | 2 | exit 4 |
| missing-node | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `basic` | `VENV/bin/python SCRATCH/runner.py tests/test_basic.py::test_nope` | zsh | 4 | exit 4 |
| none | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `none` | `VENV/bin/python SCRATCH/runner.py` | zsh | 4 | exit 0 |
| outside-rootdir | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `outer` | `VENV/bin/python SCRATCH/runner.py a/b/test_x.py c/test_y.py` | zsh | 8 | exit 1 |
| outside-rootdir-xdist | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `outer` | `VENV/bin/python SCRATCH/runner.py -n 2 a/b/test_x.py c/test_y.py` | zsh | 8 | exit 1 |
| link-relative | pytest 9.2.0, Python 3.13.5, xdist 3.9.0, asyncio 1.5.0 | `link` | `VENV/bin/python SCRATCH/runner.py tests/test_a.py` | zsh | 6 | exit 1 |
| rerun-gone-case | pytest 8.4.2, Python 3.13.5 | a parametrized test, `[1, 2]` | `VENV/bin/python runner.py --rerun test_p.py::test_p[9]` | none | 12 | exit 0 |
| collect-class | pytest 9.2.0, Python 3.13.5 | a class that cannot be collected beside tests that run | `VENV/bin/python runner.py --continue-on-collection-errors` | none | 9 | exit 1 |
| collect-class-xdist | pytest 9.2.0, Python 3.13.5 | a class that cannot be collected beside tests that run | `VENV/bin/python runner.py -n 1` | none | 9 | exit 1 |
