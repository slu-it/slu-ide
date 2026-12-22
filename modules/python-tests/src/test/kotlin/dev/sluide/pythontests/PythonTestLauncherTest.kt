package dev.sluide.pythontests

import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestRunAction
import dev.sluide.testruns.TestRunRequest
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import kotlin.test.assertEquals

/** How a launch reaches the window: the Tests tab, a terminal, or a notice whose actions lead on. */
internal class PythonTestLauncherTest {
    private val project = Path.of("/work/project")
    private val file = project.resolve("test_a.py")
    private val runnable = PythonRunnable(PythonRunKind.TEST, listOf("test_a"), 1, 1..2)

    private val request =
        TestRunRequest("pytest", project, "pytest", emptyMap(), project, { error("unused") }, null, null, { null })

    /** What each launch answers, in turn; the last one again once they are used up. */
    private val answers = mutableListOf<PythonLaunch>()
    private val calls = mutableListOf<String>()
    private val runs = mutableListOf<Pair<TestRunRequest, SourceSide?>>()
    private val notices = mutableListOf<Pair<String, List<TestRunAction>>>()

    /** What the unsaved question answers: go on or not. */
    private var goOn = true

    private fun answer() = if (answers.size > 1) answers.removeFirst() else answers.single()

    private val launcher =
        PythonTestLauncher(
            object : PythonLaunches {
                override fun launchFor(
                    path: Path,
                    done: (PythonLaunch) -> Unit,
                ) {
                    calls += "launch $path"
                    done(answer())
                }

                override fun launchFor(
                    file: Path,
                    runnable: PythonRunnable,
                    done: (PythonLaunch) -> Unit,
                ) {
                    calls += "launch $file ${runnable.names}"
                    done(answer())
                }

                override fun usePython3(root: Path) {
                    calls += "python3 $root"
                }

                override fun runInTerminal(
                    folder: Path,
                    name: String,
                    command: String,
                ) {
                    calls += "terminal $folder '$name' $command"
                }
            },
            object : PythonLaunchTargets {
                override fun run(
                    request: TestRunRequest,
                    fromSide: SourceSide?,
                ) {
                    runs += request to fromSide
                }

                override fun showNotice(
                    text: String,
                    actions: List<TestRunAction>,
                    fromSide: SourceSide?,
                ): () -> Unit {
                    notices += text to actions
                    calls += "notice $fromSide"
                    val number = notices.size
                    return { calls += "remove notice $number" }
                }

                override fun askToSaveUnder(
                    root: Path,
                    verb: String,
                ): Boolean {
                    calls += "unsaved under $root, $verb"
                    return goOn
                }
            },
        )

    private fun onlyNotice(): Pair<String, List<TestRunAction>> {
        assertEquals(1, notices.size, "one notice")
        return notices.single()
    }

    enum class Launched { PATH, RUNNABLE }

    private fun launch(
        launched: Launched,
        side: SourceSide?,
    ) {
        if (launched == Launched.PATH) launcher.launch(file, side) else launcher.launch(file, runnable, side)
    }

    @Test
    fun `tests run in the Tests tab, opened from the side the launch names`() {
        answers += PythonLaunch.Tests(request)

        launcher.launch(file, runnable, SourceSide.LEFT)
        launcher.launch(project, null)

        assertEquals(listOf(request to SourceSide.LEFT, request to null), runs)
        assertEquals(listOf("launch $file [test_a]", "launch $project"), calls)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `a script asks about the unsaved files under its folder, then runs in its terminal tab unless not`(
        goesOn: Boolean,
    ) {
        goOn = goesOn
        answers += PythonLaunch.Terminal(project, "Run main.py", "python3 main.py")

        launcher.launch(file, runnable, SourceSide.RIGHT)

        val terminal = if (goesOn) listOf("terminal $project 'Run main.py' python3 main.py") else emptyList()
        assertEquals(listOf("launch $file [test_a]", "unsaved under $project, Run") + terminal, calls)
        assertEquals(emptyList(), runs)
    }

    @Test
    fun `a problem shows as a notice with a link per way on, on the side the launch names`() {
        answers +=
            PythonLaunch.Problem(
                "No virtual environment for project.",
                listOf(
                    PythonProblemAction.RunCommand("Run uv sync", project, "uv sync (project)", "uv sync"),
                    PythonProblemAction.Retry,
                    PythonProblemAction.UsePython3(project),
                ),
            )

        launcher.launch(file, SourceSide.RIGHT)

        assertEquals("No virtual environment for project.", onlyNotice().first)
        assertEquals(listOf("Run uv sync", "Retry", "Use python3"), onlyNotice().second.map { it.label })
        assertEquals(listOf("launch $file", "notice RIGHT"), calls)
    }

    @Test
    fun `a command action runs in its terminal tab without a question`() {
        val action = PythonProblemAction.RunCommand("Run uv sync", project, "uv sync (project)", "uv sync")
        answers += PythonLaunch.Problem("x", listOf(action))
        launcher.launch(file, null)
        calls.clear()

        onlyNotice().second.single().perform()

        assertEquals(listOf("terminal $project 'uv sync (project)' uv sync"), calls)
    }

    enum class OwnLink { RETRY, USE_PYTHON3 }

    @ParameterizedTest
    @CsvSource("RETRY, true", "RETRY, false", "USE_PYTHON3, true", "USE_PYTHON3, false")
    fun `a notice goes when its own link led to the terminal, and stays when the question was cancelled`(
        link: OwnLink,
        goesOn: Boolean,
    ) {
        goOn = goesOn
        val action =
            if (link == OwnLink.RETRY) PythonProblemAction.Retry else PythonProblemAction.UsePython3(project)
        answers += PythonLaunch.Problem("x", listOf(action))
        answers += PythonLaunch.Terminal(project, "Run main.py", "python3 main.py")
        launcher.launch(file, runnable, null)

        onlyNotice().second.single().perform()

        assertEquals(if (goesOn) listOf("remove notice 1") else emptyList(), calls.filter { it.startsWith("remove") })
        // Once the terminal has it, not before.
        if (goesOn) assertEquals("remove notice 1", calls.last())
    }

    @Test
    fun `after a second problem only its notice goes`() {
        answers += PythonLaunch.Problem("x", listOf(PythonProblemAction.Retry))
        answers += PythonLaunch.Problem("y", listOf(PythonProblemAction.Retry))
        answers += PythonLaunch.Terminal(project, "Run main.py", "python3 main.py")
        launcher.launch(file, runnable, null)
        notices[0].second.single().perform()

        notices[1].second.single().perform()

        assertEquals(listOf("remove notice 2"), calls.filter { it.startsWith("remove") })
    }

    @Test
    fun `a script started from elsewhere leaves a notice`() {
        answers += PythonLaunch.Problem("x", listOf(PythonProblemAction.Retry))
        answers += PythonLaunch.Terminal(project, "Run main.py", "python3 main.py")
        launcher.launch(file, null)

        launcher.launch(project.resolve("main.py"), runnable, null)

        assertEquals(emptyList(), calls.filter { it.startsWith("remove") })
    }

    @ParameterizedTest
    @EnumSource(Launched::class)
    fun `Retry launches the same again, from the same side`(launched: Launched) {
        answers += PythonLaunch.Problem("x", listOf(PythonProblemAction.Retry))
        answers += PythonLaunch.Tests(request)
        launch(launched, SourceSide.LEFT)

        onlyNotice().second.single().perform()

        assertEquals(2, calls.count { it.startsWith("launch") })
        assertEquals(calls.first(), calls.last())
        assertEquals(listOf<Pair<TestRunRequest, SourceSide?>>(request to SourceSide.LEFT), runs)
    }

    @ParameterizedTest
    @EnumSource(Launched::class)
    fun `Use python3 is remembered before the same is launched again`(launched: Launched) {
        answers += PythonLaunch.Problem("x", listOf(PythonProblemAction.UsePython3(project)))
        answers += PythonLaunch.Tests(request)
        launch(launched, SourceSide.LEFT)
        val first = calls.first()
        calls.clear()

        onlyNotice().second.single().perform()

        assertEquals(listOf("python3 $project", first), calls)
        assertEquals(listOf<Pair<TestRunRequest, SourceSide?>>(request to SourceSide.LEFT), runs)
    }
}
