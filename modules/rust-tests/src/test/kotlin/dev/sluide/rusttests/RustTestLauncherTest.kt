package dev.sluide.rusttests

import dev.sluide.rustcommon.INSTALL_RUST_TAB
import dev.sluide.rustcommon.RUSTUP_INSTALL_COMMAND
import dev.sluide.testruns.SourceSide
import dev.sluide.testruns.TestRunAction
import dev.sluide.testruns.TestRunRequest
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** How a launch reaches the window: the Tests tab, a terminal, or a notice whose actions lead on. */
class RustTestLauncherTest {
    private val project = Path.of("/work/project")
    private val home = Path.of("/home/user")

    /** The window's project folder, as the launches see it. */
    private var openProject: Path? = project
    private val file = project.resolve("demo/src/lib.rs")

    private val runnable =
        RustRunnable(
            RunnableKind.TEST,
            "tests::it_works",
            31,
            29..33,
            false,
            listOf("test", "--package", "demo", "--lib"),
            listOf("tests::it_works", "--exact", "--nocapture", "--include-ignored"),
            project,
        )

    private val request =
        TestRunRequest(
            "cargo test",
            project,
            "cargo test",
            emptyMap(),
            project,
            { error("unused") },
            null,
            null,
            { null },
        )

    /** What each launch answers, in turn; the last one again once they are used up. */
    private var answers = mutableListOf<RustTestLaunch>()

    /** What was launched: a path, or a file and a runnable's name. */
    private val launched = mutableListOf<String>()

    /** Whether each launch loads the workspace again first. */
    private val reloads = mutableListOf<Boolean>()
    private val calls = mutableListOf<String>()

    /** What the unsaved question answers: go on or not. */
    private var goOn = true
    private val notices = mutableListOf<Pair<String, List<TestRunAction>>>()
    private var runs = mutableListOf<Pair<TestRunRequest, SourceSide?>>()

    private fun answer(): RustTestLaunch = if (answers.size > 1) answers.removeFirst() else answers.single()

    private val launcher =
        RustTestLauncher(
            object : Launches {
                override fun projectFolder() = openProject

                override fun launchFor(
                    path: Path,
                    reload: Boolean,
                    done: (RustTestLaunch) -> Unit,
                ) {
                    launched += "$path"
                    reloads += reload
                    done(answer())
                }

                override fun launchFor(
                    file: Path,
                    runnable: RustRunnable,
                    reload: Boolean,
                    done: (RustTestLaunch) -> Unit,
                ) {
                    launched += "$file ${runnable.name}"
                    reloads += reload
                    done(answer())
                }
            },
            object : LaunchTargets {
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
                ) {
                    notices += text to actions
                    calls += "notice $fromSide"
                }

                override fun runInTerminal(
                    folder: Path,
                    name: String,
                    command: String,
                ) {
                    calls += "terminal $folder '$name' $command"
                }

                override fun clearNotice() {
                    calls += "clear notice"
                }

                override fun askToSaveUnder(
                    root: Path,
                    verb: String,
                ): Boolean {
                    calls += "unsaved under $root, $verb"
                    return goOn
                }

                override fun reviewTrust() {
                    calls += "review"
                }

                override fun forgetToolchain() {
                    calls += "forget"
                }
            },
            home,
        )

    private fun action(label: String) = notices.last().second.single { it.label == label }

    @Test
    fun `tests run in the Tests tab, opened from the side the launch names`() {
        answers += RustTestLaunch.Tests(request)

        launcher.launch(file, runnable, SourceSide.LEFT)
        launcher.launch(project.resolve("demo/src"), null)

        assertEquals(listOf(request to SourceSide.LEFT, request to null), runs)
        assertEquals(listOf("$file tests::it_works", "${project.resolve("demo/src")}"), launched)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `a binary asks about the unsaved files under its folder, then runs in a terminal tab of its name unless not`(
        goesOn: Boolean,
    ) {
        goOn = goesOn
        answers += RustTestLaunch.Terminal(project, "Run demo", "cargo run --package demo --bin demo")

        launcher.launch(file, runnable, SourceSide.RIGHT)

        assertEquals(
            listOf("unsaved under $project, Run") +
                if (goesOn) {
                    listOf("terminal $project 'Run demo' cargo run --package demo --bin demo", "clear notice")
                } else {
                    emptyList()
                },
            calls,
        )
        assertEquals(emptyList(), runs)
    }

    @Test
    fun `a problem shows as a notice with an action per way on, on the side the launch names`() {
        answers +=
            RustTestLaunch.Problem(
                "No cargo found.",
                listOf(ProblemAction.REVIEW_TRUST, ProblemAction.INSTALL_RUST, ProblemAction.RETRY),
            )

        launcher.launch(file, runnable, SourceSide.RIGHT)

        assertEquals("No cargo found.", notices.single().first)
        assertEquals(listOf("Review…", "Install Rust…", "Retry"), notices.single().second.map { it.label })
        assertEquals(listOf("notice RIGHT"), calls)
    }

    @Test
    fun `Review opens the trust dialog`() {
        answers +=
            RustTestLaunch.Problem("Cargo is off until the folder is trusted.", listOf(ProblemAction.REVIEW_TRUST))
        launcher.launch(file, null)
        calls.clear()

        action("Review…").perform()

        assertEquals(listOf("review"), calls)
    }

    @Test
    fun `Install Rust runs rustup's installer in a terminal of the runnable's workspace, the project folder or home`() {
        answers += RustTestLaunch.Problem("No cargo found.", listOf(ProblemAction.INSTALL_RUST))
        val workspace = Path.of("/elsewhere/ws")
        launcher.launch(file, runnable.copy(workspaceRoot = workspace), null)
        launcher.launch(file, null)
        openProject = null // closed between the launch and its answer
        launcher.launch(file, null)
        calls.clear()

        notices.forEach { it.second.single().perform() }

        assertEquals(
            listOf(
                "terminal $workspace '$INSTALL_RUST_TAB' $RUSTUP_INSTALL_COMMAND",
                "terminal $project '$INSTALL_RUST_TAB' $RUSTUP_INSTALL_COMMAND",
                "terminal $home '$INSTALL_RUST_TAB' $RUSTUP_INSTALL_COMMAND",
            ),
            calls,
        )
    }

    @ParameterizedTest
    @EnumSource(Retried::class)
    fun `Retry forgets the toolchain lookup, then launches the same again`(retried: Retried) {
        answers += RustTestLaunch.Problem("No cargo found.", listOf(ProblemAction.RETRY))
        answers += RustTestLaunch.Tests(request)
        if (retried ==
            Retried.RUNNABLE
        ) {
            launcher.launch(file, runnable, SourceSide.LEFT)
        } else {
            launcher.launch(file, SourceSide.LEFT)
        }
        calls.clear()

        action("Retry").perform()

        assertEquals(listOf("forget"), calls)
        assertEquals(2, launched.size)
        assertEquals(launched[0], launched[1])
        assertEquals(listOf(false, false), reloads)
        assertSame(request, runs.single().first)
        assertEquals(SourceSide.LEFT, runs.single().second)
    }

    @ParameterizedTest
    @EnumSource(Retried::class)
    fun `Retry after a failed load launches the same again, loading the workspace first`(retried: Retried) {
        answers += RustTestLaunch.Problem("Could not load the packages: bad manifest", listOf(ProblemAction.RELOAD))
        answers += RustTestLaunch.Tests(request)
        if (retried == Retried.RUNNABLE) {
            launcher.launch(file, runnable, SourceSide.LEFT)
        } else {
            launcher.launch(file, SourceSide.LEFT)
        }
        calls.clear()

        action("Retry").perform()

        assertEquals(emptyList(), calls, "cargo was found: no new lookup")
        assertEquals(2, launched.size)
        assertEquals(launched[0], launched[1])
        assertEquals(listOf(false, true), reloads)
        assertSame(request, runs.single().first)
        assertEquals(SourceSide.LEFT, runs.single().second)
    }

    enum class Retried { FILE, RUNNABLE }
}
