package dev.sluide.pythontests.run

import dev.sluide.testruns.TestId
import dev.sluide.testruns.TestOutputParser
import dev.sluide.testruns.TestRunRequest
import dev.sluide.testruns.WindowForm
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** The command line is one argument of the shell, which the system limits (128 KiB on Linux). */
private const val MAX_COMMAND_BYTES = 100 * 1024

/**
 * The paths of one run: the window's project folder and the working [folder] as the window names them, and their real
 * paths, which pytest reports. Reads the file system when made: off the FX thread.
 */
internal class ProjectPaths(
    val window: Path,
    val folder: Path,
) {
    val realFolder: Path = WindowForm.realOf(folder)

    /** A link on the way to the working folder may leave the project folder's real path, so it is asked first. */
    private val inFolder = WindowForm(folder, realFolder)
    private val inProject = WindowForm(window, WindowForm.realOf(window))

    /** [path] in the window's form if it lies below the working folder or the project folder. */
    fun of(path: Path): Path {
        val normal = path.normalize()
        return if (normal.startsWith(realFolder)) inFolder.of(normal) else inProject.of(normal)
    }
}

/**
 * Builds the [TestRunRequest]s of one working folder (ADR 0218): the command line that runs Thoreau's [runner] with
 * [python], the parser of its report, the links into the project and [navigate]. Each [request] has its own
 * [ReportedTests], which its reruns share.
 */
internal class PytestRequests(
    private val paths: ProjectPaths,
    /** What runs: the path of the virtual environment's python, or `python3`. */
    private val python: String,
    /** What the parser's messages call it: `.venv`, `python3`. */
    private val interpreter: String,
    private val runner: Path,
    private val parser: (folder: Path, python: String, tests: ReportedTests) -> TestOutputParser,
    private val navigate: (TestId, ReportedTest?) -> Unit,
) {
    fun request(target: PytestTarget): TestRunRequest {
        lateinit var original: TestRunRequest
        val selection = listOfNotNull(pytestArgument(paths.folder, target))
        original = request(selection, emptyList(), ReportedTests()) { original }
        return original
    }

    /**
     * [selection] are the arguments, [options] the runner's own, before them; [original] is the request the reruns
     * started from.
     */
    private fun request(
        selection: List<String>,
        options: List<String>,
        tests: ReportedTests,
        original: () -> TestRunRequest,
    ): TestRunRequest =
        TestRunRequest(
            label = pytestLabel(selection),
            folder = paths.folder,
            commandLine = pytestCommandLine(python, runner, options + selection),
            environment = emptyMap(),
            unsavedRoot = paths.folder,
            parser = {
                // No options: the request's own run, which says anew how pytest is set up.
                if (options.isEmpty()) tests.settings = null
                parser(paths.realFolder, interpreter, tests)
            },
            rerunFailed = { failed -> rerun(failed, tests, original) },
            navigate = { id -> navigate(id, tests[id]) },
            resolveLink = ::resolveLink,
            reportVariable = REPORT_VARIABLE,
        )

    /**
     * The request for the [failed] tests: their exact cases; if that command line is too long, the tests without their
     * cases; then their files; then, as the system would refuse even that line, the [original] request again.
     */
    private fun rerun(
        failed: List<TestId>,
        tests: ReportedTests,
        original: () -> TestRunRequest,
    ): TestRunRequest {
        val targets =
            failed.map { id ->
                val test = tests[id]
                // Without a report only the suite is known, the file as named from the working folder.
                if (test == null) {
                    PytestTarget(paths.realFolder.resolve(id.suite))
                } else {
                    PytestTarget(test.file, test.names, test.parameter)
                }
            }
        val levels =
            sequenceOf(
                { targets },
                { targets.map { it.copy(parameter = null) } },
                { targets.map { PytestTarget(it.file) } },
            ).map { level -> level().mapNotNull { pytestArgument(paths.realFolder, it) }.distinct() }
        val options = listOf(RERUN_ARGUMENT) + rerunSettings(tests.settings, targets.map { it.file })
        val selection =
            levels.firstOrNull { fits(pytestCommandLine(python, runner, options + it)) } ?: return original()
        return request(selection, options, tests, original)
    }

    private fun fits(commandLine: String) = commandLine.toByteArray().size <= MAX_COMMAND_BYTES

    /** The file a path of the output stands for: relative to the working folder, or absolute, below the project. */
    private fun resolveLink(text: String): Path? =
        try {
            // resolve() of an absolute path is that path, which may be a real one.
            val file = paths.of(paths.folder.resolve(text))
            file.takeIf { it.startsWith(paths.window) && Files.isRegularFile(it) }
        } catch (_: InvalidPathException) {
            null
        }
}
