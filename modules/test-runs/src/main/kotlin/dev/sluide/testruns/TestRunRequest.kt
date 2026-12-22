package dev.sluide.testruns

import java.nio.file.Path

/**
 * One test run as a language module builds it (ADR 0217): what runs, where, and how its output is read.
 */
class TestRunRequest(
    /** How the run is named: in the Tests tab, the stop question and the background task row (`cargo test -p demo`). */
    val label: String,
    /** The working folder of the command. */
    val folder: Path,
    /** The command line, run by the user's login shell; every value in it quoted. */
    val commandLine: String,
    /** Variables added to Thoreau's environment for the run (`CARGO_TERM_COLOR=never`). */
    val environment: Map<String, String>,
    /** The folder whose unsaved files are asked about before the run. */
    val unsavedRoot: Path,
    /** A new parser for each run of this request. */
    val parser: () -> TestOutputParser,
    /** The request that runs only the [failed] tests again; `null` if the tool cannot. */
    val rerunFailed: ((failed: List<TestId>) -> TestRunRequest)?,
    /** Opens the source of a test; `null` if the tool cannot find it. */
    val navigate: ((TestId) -> Unit)?,
    /** The file a path printed in the output (`src/lib.rs`) stands for, or `null`. */
    val resolveLink: (String) -> Path?,
    /** The verb of the questions before the run ("Save and Test", "Test Saved Versions"). */
    val verb: String = "Test",
    /**
     * Names the environment variable that gets the absolute path of a report file, new and empty for each run, whose
     * lines go to [TestOutputParser.report] and not into the log; `null`: none.
     */
    val reportVariable: String? = null,
)
