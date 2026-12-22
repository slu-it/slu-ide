"""Runs pytest for Thoreau and reports the tests as JSON lines into the file THOREAU_PYTEST_REPORT names.

Usage: <python> runner.py [--rerun] <pytest arguments>. Python 3.8+, pytest 7+, nothing else.
--rerun (never passed to pytest): the arguments are node ids of failed tests, behind options that start with "-".
When pytest finds one of them no more, it runs nothing; the runner then starts again with less precise arguments:
without the cases, then the files alone.
The process a test spawns with multiprocessing imports this file again: the top level only defines things.
"""
import io
import json
import os
import sys

REPORT_VARIABLE = "THOREAU_PYTEST_REPORT"
RERUN = "--rerun"
# What the texts of one event hold together, in UTF-16 units, so that a character outside the BMP counts twice. JSON
# writes one unit as at most 6 bytes (\uXXXX; such a character as two of them, 12 bytes), so the texts of a line stay
# below 6 * 2 Mi = 12 MiB and leave 4 MiB of the 16 MiB a line may have for the rest.
MAX_TEXT = 2 * 1024 * 1024
ITEM = 200  # what one entry of a list costs besides its texts: its keys and punctuation
# What the texts of all tests of a run hold together, so that a run cannot fill the disk and then Thoreau's memory: the
# passed tests' (rarely read) and all others'. Past its budget a test keeps the end of its texts.
PASSED_TEXT = 32 * 1024 * 1024
OTHER_TEXT = 128 * 1024 * 1024
KEPT_TEXT = 4 * 1024


class ReportFile:
    """Appends one JSON object per line, each with one write to the kernel, so a kill loses no finished line.

    Tests may close or replace any file descriptor, change the folder, fork, or patch `os`: the descriptor is checked
    before each write and opened again by its absolute path, a forked child writes nothing, and the functions are
    bound here, before a test can replace them.
    """

    def __init__(self, path):
        self.error = None  # the first failed write
        self._path = os.path.abspath(path)
        self._encode = json.JSONEncoder(ensure_ascii=True).encode
        self._open, self._write, self._fstat, self._getpid = os.open, os.write, os.fstat, os.getpid
        self._flags = os.O_WRONLY | os.O_APPEND | getattr(os, "O_BINARY", 0) | getattr(os, "O_NOINHERIT", 0)
        self._pid = self._getpid()
        self._fd = self._open(self._path, self._flags | os.O_CREAT, 0o600)
        self._file = self._identity()

    def _identity(self):
        status = self._fstat(self._fd)
        return status.st_dev, status.st_ino

    def _is_open(self):
        try:
            return self._identity() == self._file
        except OSError:
            return False

    def event(self, name, **fields):
        """Never raises: a report that cannot be written (a full disk, a size limit) must not change the run."""
        try:
            if self._getpid() != self._pid:
                return
            data = (self._encode(dict({"event": name}, **fields)) + "\n").encode("ascii")
            if not self._is_open():
                # The number may belong to a file of the test by now: never close it.
                self._fd = self._open(self._path, self._flags)
            while data:
                data = data[self._write(self._fd, data):]
        except Exception as error:  # noqa: BLE001
            self.error = self.error or error


def units_of(text):
    return len(text.encode("utf-16-le", "surrogatepass")) // 2


class Budget:
    """What is left for the texts of one event; a text that does not fit keeps its end and says so."""

    def __init__(self, limit=MAX_TEXT):
        self.limit = self.left = limit

    def take(self, text):
        text = str(text)
        units = units_of(text)
        if units <= self.left:
            self.left -= units
            return text
        kept = text[-self.left:] if self.left > 0 else ""
        while kept and units_of(kept) > self.left:
            kept = kept[(units_of(kept) - self.left + 1) // 2:]
        self.left -= units_of(kept)
        return "[... %d characters cut ...]\n%s" % (len(text) - len(kept), kept)


def longrepr_text(report):
    """The failure as pytest prints it, its rules (`_ _ _`) 80 wide instead of as wide as the terminal."""
    longrepr = report.longrepr
    if isinstance(longrepr, str):
        return longrepr  # longreprtext would put xdist's "[gw0] linux -- Python ..." line in front
    try:
        if hasattr(longrepr, "toterminal"):
            from _pytest._io import TerminalWriter

            text = io.StringIO()
            writer = TerminalWriter(text)
            writer.hasmarkup = False
            writer.fullwidth = 80
            longrepr.toterminal(writer)
            return text.getvalue().strip()
    except Exception:  # noqa: BLE001
        pass  # private API: fall back to the public text
    try:
        return report.longreprtext
    except Exception as error:  # noqa: BLE001
        return "The failure cannot be printed: %r" % error


def reason_of(report):
    """Why a report was skipped, or what an expected failure says."""
    if hasattr(report, "wasxfail"):
        reason = str(report.wasxfail)
        return reason[len("reason: "):] if reason.startswith("reason: ") else reason
    longrepr = report.longrepr
    reason = str(longrepr[2]) if isinstance(longrepr, tuple) and len(longrepr) == 3 else str(longrepr or "")
    return reason[len("Skipped: "):] if reason.startswith("Skipped: ") else reason


def subtest_label(report):
    context = report.context
    parts = ["[%s]" % context.msg] if context.msg is not None else []
    if context.kwargs:
        parts.append("(%s)" % ", ".join("%s=%s" % pair for pair in context.kwargs.items()))
    return " ".join(parts) or "(<subtest>)"


def is_subtest(report):
    return hasattr(report, "context") and hasattr(report.context, "kwargs")


def sections_of(report, budget):
    sections = []
    for title, text in report.sections:
        if text and budget.left > 0:
            budget.left -= ITEM
            sections.append({"title": budget.take(title), "text": budget.take(text)})
    return sections


def subtests_of(reports, budget):
    """The subtests that fit, the failed ones first to get room, in their own order; and how many did not fit."""
    kept = {}
    for index in sorted(range(len(reports)), key=lambda i: not reports[i].failed):
        if budget.left < ITEM:
            break
        budget.left -= ITEM
        r = reports[index]
        label = budget.take(subtest_label(r))
        text = longrepr_text(r) if r.failed else reason_of(r) if r.skipped else ""
        kept[index] = {
            "label": label,
            "outcome": r.outcome,
            "text": budget.take(text),
            "output": sections_of(r, budget),
        }
    return [kept[index] for index in sorted(kept)], len(reports) - len(kept)


def create_plugin(pytest, report_file):
    class ThoreauReport:
        def __init__(self):
            self.root = os.getcwd()
            self.item = None  # the running test; stays None in the controller of pytest-xdist
            self.reports = {}  # by node id: the reports of the tests that run
            self.collected = False
            self.found_nothing = False
            self.dist = "no"  # how pytest-xdist distributes the tests
            self.passed_left, self.other_left = PASSED_TEXT, OTHER_TEXT

        def _safely(self, function, *args):
            """A mistake here must not end the user's run as pytest's INTERNALERROR."""
            try:
                function(*args)
            except Exception as error:  # noqa: BLE001
                self._report_error(error)

        def _report_error(self, error):
            try:
                report_file.event("reporterError", text=Budget().take(repr(error)))
            except Exception:  # noqa: BLE001
                pass

        def _absolute(self, path):
            return os.path.normpath(os.path.join(self.root, path))

        # --- session and collection

        def pytest_sessionstart(self, session):
            self.root = str(session.config.rootpath)
            self.dist = session.config.getoption("dist", "no")
            self._safely(self._report_session, session.config)

        def _report_session(self, config):
            """What a rerun passes back, so that it runs as this run did."""
            inifile = config.inipath
            report_file.event(
                "session",
                rootdir=self.root,
                inifile=None if inifile is None else str(inifile),
                confcutdir=self._confcutdir(config),
            )

        def _confcutdir(self, config):
            """pytest's private option: without it the rest of the session is still reported."""
            try:
                confcutdir = config.known_args_namespace.confcutdir
                if confcutdir is None:
                    return None
                # As pytest resolves it.
                return os.path.normpath(os.path.join(str(config.invocation_params.dir), str(confcutdir)))
            except Exception:  # noqa: BLE001
                return None

        def pytest_collection_finish(self, session):
            """After deselection (-k, -m). Not called in the controller of xdist: the next hook tells it."""
            self._safely(lambda: self._report_collected([self._file_of(item.nodeid, item) for item in session.items]))

        @pytest.hookimpl(optionalhook=True)
        def pytest_xdist_node_collection_finished(self, node, ids):
            self._safely(lambda: self._report_collected([self._file_of(nodeid) for nodeid in ids]))

        def _file_of(self, nodeid, item=None, location=None):
            """The absolute test file; None if only xdist's ids are known and pytest left the path out of them."""
            path = getattr(item, "path", None)
            if path is not None:
                return str(path)
            path = nodeid.partition("::")[0]
            if not path and location is not None:  # a file outside of rootdir: "::test_x"
                path = location[0]
            return self._absolute(path) if path else None

        def _report_collected(self, files):
            if self.collected:
                return
            self.collected = True
            self.found_nothing = not files
            counts = {}
            for file in files:
                counts[file] = counts.get(file, 0) + 1
            report_file.event("collected", files=[{"file": f, "tests": n} for f, n in counts.items()])

        def pytest_collectreport(self, report):
            if report.failed:
                self._safely(self._report_collection, "collectionFailed", report, longrepr_text)
            elif report.skipped:
                self._safely(self._report_collection, "collectionSkipped", report, reason_of)

        def _report_collection(self, event, report, text_of):
            file = self._file_of(report.nodeid)
            report_file.event(event, id=report.nodeid, file=file, text=Budget().take(text_of(report)))

        # --- tests

        @pytest.hookimpl(tryfirst=True)
        def pytest_runtest_protocol(self, item, nextitem):
            self.item = item

        def pytest_runtest_logstart(self, nodeid, location):
            self._safely(self._report_started, nodeid, location)

        def _report_started(self, nodeid, location):
            self.reports[nodeid] = []
            item = self.item if self.item is not None and self.item.nodeid == nodeid else None
            if item is None:  # xdist's controller has the node id only
                names, param = self._parts(nodeid)
            elif isinstance(item, pytest.Function):
                names = self._groups(item) + [getattr(item, "originalname", None) or item.name]
                callspec = getattr(item, "callspec", None)
                param = callspec.id if callspec is not None else None
            else:  # another plugin's item: its name may hold anything
                names, param = self._groups(item) + [item.name], None
            report_file.event(
                "started",
                id=nodeid,
                file=self._file_of(nodeid, item, location),
                names=names,
                param=param,
                definedIn=self._absolute(location[0]),
                line=location[1],
            )

        def _groups(self, item):
            """The classes and other groups around an item in its file, as its parent's node id names them."""
            # A group may be a File itself (pytest-describe's blocks are Modules): the test file is the first.
            for node in item.listchain():
                if isinstance(node, pytest.File) and node.path == item.path:
                    return item.parent.nodeid[len(node.nodeid):].split("::")[1:]
            return []

        def _parts(self, nodeid):
            rest = nodeid.partition("::")[2]
            # xdist appends the group to the id, up to 3.6; this is its own rule for finding it again.
            if self.dist == "loadgroup" and rest.rfind("@") > rest.rfind("]"):
                rest = rest[:rest.rfind("@")]
            param = None
            if rest.endswith("]") and "[" in rest:  # pytest's own rule: NodeId.parse, _pytest/nodeid.py
                rest, _, param = rest.partition("[")
                param = param[:-1]
            return rest.split("::"), param

        def pytest_runtest_logreport(self, report):
            self._safely(self._add_report, report)

        def _add_report(self, report):
            self.reports.setdefault(report.nodeid, []).append(report)
            if report.when not in ("setup", "call", "teardown"):  # xdist, for a test whose worker died: no logfinish
                self._report_finished(report.nodeid)

        def pytest_runtest_logfinish(self, nodeid, location):
            self._safely(self._report_finished, nodeid)

        def _report_finished(self, nodeid):
            reports = self.reports.pop(nodeid, [])
            tests = [r for r in reports if not is_subtest(r) and r.outcome in ("passed", "failed", "skipped")]
            subtests = [r for r in reports if is_subtest(r)]
            if not tests or any(r.outcome == "rerun" for r in reports):  # pytest-rerunfailures starts it again
                return
            crashed = any(r.when not in ("setup", "call", "teardown") for r in tests)
            failed = [r for r in tests if r.failed]
            expected = [r for r in tests if hasattr(r, "wasxfail")]
            skipped = [r for r in tests if r.skipped]
            skip = None  # the report that says why
            if crashed:
                outcome = "crashed"
            elif failed or any(r.failed for r in subtests):
                outcome = "failed"
            elif skipped:
                outcome, skip = "xfailed" if hasattr(skipped[0], "wasxfail") else "skipped", skipped[0]
            elif expected:
                outcome, skip = "xpassed", expected[0]
            else:
                outcome = "passed"
            try:
                texts = self._texts(outcome, crashed, failed, skip, subtests, tests[-1])
            except Exception as error:  # noqa: BLE001
                self._report_error(error)  # the outcome still counts: without it the test would seem to crash
                texts = {"reason": None, "failures": [], "subtests": [], "output": []}
            report_file.event(
                "finished",
                id=nodeid,
                outcome=outcome,
                duration=round(sum(r.duration for r in tests), 6),
                **texts,
            )

        def _texts(self, outcome, crashed, failed, skip, subtests, last):
            """The texts of a finished test, out of the run's budget for its outcome."""
            left = self.passed_left if outcome == "passed" else self.other_left
            budget = Budget(min(MAX_TEXT, max(left, KEPT_TEXT)))
            failures = [
                {"phase": "crash" if crashed else r.when, "text": budget.take(longrepr_text(r))} for r in failed
            ]
            reason = None if skip is None else budget.take(reason_of(skip))
            entries, left_out = subtests_of(subtests, budget)
            output = sections_of(last, budget)  # each report repeats the sections of the phases before it
            if len(output) < sum(1 for _, text in last.sections if text):
                output.append({"title": "more captured output left out", "text": ""})
            if left_out:
                output.append({"title": "%d more subtests left out" % left_out, "text": ""})
            left = max(0, left - (budget.limit - budget.left))
            if outcome == "passed":
                self.passed_left = left
            else:
                self.other_left = left
            return {"reason": reason, "failures": failures, "subtests": entries, "output": output}

        # --- the end

        def pytest_keyboard_interrupt(self, excinfo):
            """KeyboardInterrupt (Ctrl-C), Exit (pytest.exit()) or Interrupted (e.g. "1 error during collection")."""
            self._safely(
                lambda: report_file.event("interrupted", type=excinfo.typename, text=Budget().take(excinfo.value))
            )

        def pytest_internalerror(self, excrepr):
            self._safely(lambda: report_file.event("internalError", text=Budget().take(excrepr)))

    return ThoreauReport()


class NoReport:
    def __init__(self, error=None):
        self.error = error  # why there is no report although one was asked for

    def event(self, name, **fields):
        pass


def say_unwritten(report_file):
    """One line for the user when results are missing in Thoreau, which else would show a run as smaller than it was."""
    error = report_file.error
    if error is None:
        return
    reason = getattr(error, "strerror", None) or error
    try:
        print("Thoreau: the test results could not be written: %s" % reason, file=sys.stderr, flush=True)
    except Exception:  # noqa: BLE001
        pass  # a test closed stderr


def narrower(arguments):
    """Less precise node ids after pytest found one of them no more: without the cases, then only the files. Options
    start with "-", which no node id does, and stay as they are."""
    options = [argument for argument in arguments if argument.startswith("-")]
    split = [argument.partition("::") for argument in arguments if not argument.startswith("-")]
    # A case ends its id in "]"; a "[" elsewhere is part of another plugin's item name.
    if any(rest.endswith("]") and "[" in rest for _, _, rest in split):
        narrowed = [
            file + separator + (rest.partition("[")[0] if rest.endswith("]") else rest)
            for file, separator, rest in split
        ]
        what = "all their cases"
    elif any(separator for _, separator, _ in split):
        narrowed = [file for file, _, _ in split]
        what = "all tests of their files"
    else:
        return None, None
    return options + list(dict.fromkeys(narrowed)), what


def interpreter_flags():
    """The options python was started with, for starting it again."""
    original = getattr(sys, "orig_argv", None)  # 3.10+
    if original is not None:
        return original[1:len(original) - len(sys.argv)]
    import subprocess

    return subprocess._args_from_interpreter_flags()  # what multiprocessing starts its children with


def main():
    # The tests and what they start see the environment and sys.path that `python -m pytest` gives them.
    environment = dict(os.environ)  # before pytest, its plugins and the conftest files change it: for a restart
    path = os.environ.pop(REPORT_VARIABLE, None)
    script, folder, flags = os.path.abspath(__file__), os.getcwd(), interpreter_flags()
    arguments = sys.argv[1:]
    rerun = arguments[:1] == [RERUN]
    if rerun:
        arguments = arguments[1:]
        del sys.argv[1]  # the tests see the arguments pytest sees
    if not getattr(sys.flags, "safe_path", False):  # python -P, PYTHONSAFEPATH: neither form adds a folder
        sys.path[0] = os.getcwd()
    report_file = NoReport()
    if path:
        try:
            report_file = ReportFile(path)
        except Exception as error:  # noqa: BLE001
            report_file = NoReport(error)  # the run goes on
    python = "%d.%d.%d" % sys.version_info[:3]
    try:
        import pytest
    except ModuleNotFoundError as error:
        if error.name != "pytest":
            raise
        report_file.event("pytestMissing", python=python, executable=sys.executable)
        print("pytest is not installed for %s" % sys.executable, file=sys.stderr)
        return 1
    sys.argv[0] = os.path.join(os.path.dirname(os.path.abspath(pytest.__file__)), "__main__.py")
    report_file.event("run", version=1, python=python, pytest=pytest.__version__, folder=folder)
    plugin = create_plugin(pytest, report_file)
    # A copy: pytest puts the project's addopts into the list it is given, and a restart starts from the arguments.
    code = int(pytest.main(list(arguments), plugins=[plugin]))
    report_file.event("ended", exitCode=code)
    sys.stdout.flush()
    say_unwritten(report_file)
    # A node id pytest does not know: nothing ran, and pytest ends with 4. 5, "no tests", says that the project
    # deselected them; some pytest-xdist says it for an unknown id too, so under xdist the two cannot be told apart.
    if rerun and (code == 4 or (code == 5 and plugin.dist != "no")) and plugin.found_nothing:
        narrowed, what = narrower(arguments)
        if narrowed is not None:
            print("Thoreau: not all of these tests exist any more; running %s." % what, flush=True)
            sys.stderr.flush()
            os.chdir(folder)
            os.execve(sys.executable, [sys.executable] + flags + [script, RERUN] + narrowed, environment)
    return 0 if code == 5 else code  # 5: no tests


if __name__ == "__main__":
    sys.exit(main())
