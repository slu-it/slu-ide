package dev.sluide.pythontests

import dev.sluide.testruns.TestRunRequest
import java.nio.file.Path

/** What a launch comes to: a run for the Tests tab, a terminal command, or a reason it cannot start. */
sealed interface PythonLaunch {
    data class Tests(
        val request: TestRunRequest,
    ) : PythonLaunch

    /** A script's run, for a terminal tab named [name] in [folder] ("Run src/main.py"). */
    data class Terminal(
        val folder: Path,
        val name: String,
        val commandLine: String,
    ) : PythonLaunch

    /** Nothing can run: [text] says why, [actions] are the ways on. */
    data class Problem(
        val text: String,
        val actions: List<PythonProblemAction>,
    ) : PythonLaunch
}

/** A way on from a [PythonLaunch.Problem]. */
sealed interface PythonProblemAction {
    /** A link [label] that runs [commandLine] in [folder], in a terminal tab named [tab]. */
    data class RunCommand(
        val label: String,
        val folder: Path,
        val tab: String,
        val commandLine: String,
    ) : PythonProblemAction

    /** Launch the same again. */
    data object Retry : PythonProblemAction

    /** Run the project of [root] with `python3` from now on, and launch again. */
    data class UsePython3(
        val root: Path,
    ) : PythonProblemAction
}
