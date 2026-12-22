package dev.sluide.pythontests.run

/** The environment variable that names the report file for `runner.py` (`TestRunRequest.reportVariable`). */
internal const val REPORT_VARIABLE = "THOREAU_PYTEST_REPORT"

/**
 * `runner.py`'s own first argument for a rerun of failed tests: when pytest finds one of the cases no longer, the runner
 * starts again without the cases, then with the files alone.
 */
internal const val RERUN_ARGUMENT = "--rerun"
