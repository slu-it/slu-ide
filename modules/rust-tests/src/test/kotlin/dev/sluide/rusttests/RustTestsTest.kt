package dev.sluide.rusttests

import dev.sluide.cargo.model.CargoPackage
import dev.sluide.cargo.model.CargoTarget
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.model.TargetKind
import dev.sluide.cargo.session.CargoLoad
import dev.sluide.testruns.TestId
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

internal class RustTestsTest {
    @TempDir
    lateinit var tmp: Path

    private val project: Path get() = tmp.toRealPath().resolve("project")

    private class FakeStates : CargoStates {
        var current: CargoLoad = CargoLoad.NotLoaded
        val asked = mutableListOf<Path>()
        val loads = mutableListOf<Path>()
        val listeners = mutableListOf<() -> Unit>()
        var subscriptions = 0
        var whenLoading: () -> Unit = {}

        override fun state(root: Path): CargoLoad {
            asked.add(root)
            return current
        }

        override fun load(root: Path) {
            loads.add(root)
            current = CargoLoad.Loading
            whenLoading()
        }

        override fun onChange(listener: () -> Unit): AutoCloseable {
            listeners += listener
            subscriptions++
            return AutoCloseable {
                listeners -= listener
                subscriptions--
            }
        }

        fun change(to: CargoLoad) {
            current = to
            listeners.toList().forEach { it() }
        }
    }

    private val states = FakeStates()
    private val queue = mutableListOf<Runnable>()
    private val opened = mutableListOf<Pair<Path, Int>>()
    private var cargo: String? = null

    private fun tests() =
        RustTests(states, { cargo }, { file, line -> opened += file to line }).apply {
            projectFolder = { project }
            lookups = Executor { it.run() }
            dispatch = { queue += it }
        }

    private fun pump() {
        while (queue.isNotEmpty()) queue.removeFirst().run()
    }

    private fun write(
        relative: String,
        text: String = "",
    ): Path {
        val file = project.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
        return file
    }

    @BeforeTest
    fun layout() {
        write("Cargo.toml", "[workspace]\nmembers = [\"demo\"]\n")
        write("demo/Cargo.toml", "[package]\nname = \"demo\"\n")
        write("demo/src/lib.rs", "fn a() {}")
        write("demo/src/a.rs", "fn b() {}")
    }

    private fun workspace() =
        CargoWorkspace(
            project,
            listOf(
                CargoPackage(
                    "demo",
                    "0.1.0",
                    project.resolve("demo/Cargo.toml"),
                    listOf(CargoTarget("demo", TargetKind.LIB, project.resolve("demo/src/lib.rs"), emptyList())),
                ),
            ),
        )

    private fun launch(
        path: Path,
        tests: RustTests = tests(),
    ): MutableList<RustTestLaunch> {
        val results = mutableListOf<RustTestLaunch>()
        tests.launchFor(path) { results += it }
        return results
    }

    // appliesTo

    @Test
    fun `a rust file and a folder inside a package apply`() {
        val tests = tests()

        assertTrue(tests.appliesTo(project.resolve("demo/src/lib.rs")))
        assertTrue(tests.appliesTo(project.resolve("demo/src")))
        assertTrue(tests.appliesTo(project.resolve("demo")))
        assertTrue(tests.appliesTo(project))
    }

    @Test
    fun `a rust file applies whatever the case of its extension, another file does not`() {
        val upper = write("demo/src/UPPER.RS")
        val text = write("demo/src/notes.txt")

        assertTrue(tests().appliesTo(upper))
        assertFalse(tests().appliesTo(text))
    }

    @Test
    fun `a folder with no manifest in it or above it up to the project does not apply`() {
        write("plain/x.rs")
        Files.delete(project.resolve("Cargo.toml"))
        Files.delete(project.resolve("demo/Cargo.toml"))
        Files.writeString(tmp.toRealPath().resolve("Cargo.toml"), "[package]")

        assertFalse(tests().appliesTo(project.resolve("plain/x.rs")))
        assertFalse(tests().appliesTo(project.resolve("plain")))
        assertFalse(tests().appliesTo(project))
    }

    @Test
    fun `a file that is not rust or does not exist does not apply`() {
        write("demo/README.md")
        val tests = tests()

        assertFalse(tests.appliesTo(project.resolve("demo/README.md")))
        assertFalse(tests.appliesTo(project.resolve("demo/Cargo.toml")))
        assertFalse(tests.appliesTo(project.resolve("demo/src/gone.rs")))
        assertFalse(tests.appliesTo(project.resolve("demo/gone")))
    }

    @Test
    fun `a path outside the project or without a project does not apply`() {
        val outside = tmp.toRealPath().resolve("elsewhere/x.rs")
        Files.createDirectories(outside.parent)
        Files.writeString(outside, "")
        val unset = tests().apply { projectFolder = { null } }

        assertFalse(tests().appliesTo(outside))
        assertFalse(unset.appliesTo(project.resolve("demo/src/lib.rs")))
    }

    @ParameterizedTest
    @ValueSource(strings = [".hidden", "target", "node_modules", "build", "out"])
    fun `a package below a folder the trust check does not enter does not apply`(skipped: String) {
        val file = write("$skipped/pkg/src/lib.rs")
        write("$skipped/pkg/Cargo.toml")

        assertFalse(tests().appliesTo(file))
        assertFalse(tests().appliesTo(file.parent))
    }

    @ParameterizedTest
    @ValueSource(strings = ["build", "out", "node_modules", "target"])
    fun `a module folder inside a package applies whatever its name is`(name: String) {
        assertTrue(tests().appliesTo(write("demo/src/$name/mod.rs")))
        assertTrue(tests().appliesTo(project.resolve("demo/src/$name")))
    }

    @Test
    fun `a package the trust check does not reach does not apply`() {
        var deep = "demo"
        repeat(8) { deep += "/d" }
        write("$deep/Cargo.toml")
        val file = write("$deep/src/lib.rs")

        assertFalse(tests().appliesTo(file))
    }

    @Test
    fun `a package below a symlinked folder does not apply`() {
        val real = write("realdir/pkg/Cargo.toml").parent.parent
        Files.createSymbolicLink(project.resolve("link"), real)
        write("realdir/pkg/src/lib.rs")

        assertFalse(tests().appliesTo(project.resolve("link/pkg/src/lib.rs")))
    }

    @Test
    fun `the default lookups run on a thread of their own, and the answer is dispatched from it`() {
        val seen = java.util.concurrent.LinkedBlockingQueue<String>()
        val tests =
            RustTests(states, { null }, { _, _ -> }).apply {
                projectFolder = { project }
                dispatch = { seen.add(Thread.currentThread().name) }
            }
        tests.launchFor(project.resolve("demo/src/a.rs")) {}

        assertEquals("Rust tests", seen.poll(10, java.util.concurrent.TimeUnit.SECONDS))
    }

    // launchFor(path)

    @Test
    fun `a loaded workspace gives the run of the file, built on the FX dispatch, once`() {
        states.current = CargoLoad.Loaded(workspace(), stale = false)
        val results = launch(project.resolve("demo/src/a.rs"))

        assertEquals(emptyList(), results)
        pump()

        val request = assertIs<RustTestLaunch.Tests>(results.single()).request
        assertEquals("cargo test -p demo --lib -- a::", request.label)
        assertEquals(listOf(project), states.asked.distinct())
        assertEquals(emptyList(), states.loads)
        assertEquals(0, states.subscriptions)
    }

    @Test
    fun `the cargo path of the settings is the command's program`() {
        states.current = CargoLoad.Loaded(workspace(), stale = false)
        cargo = "/opt/cargo/bin/cargo"
        val results = launch(project.resolve("demo/src/a.rs"))
        pump()

        val request = assertIs<RustTestLaunch.Tests>(results.single()).request
        assertTrue(request.commandLine.startsWith("/opt/cargo/bin/cargo test --no-fail-fast -p demo --lib"))
    }

    @Test
    fun `the workspace root is the one of the manifests above the file`() {
        states.current = CargoLoad.Loaded(workspace(), stale = false)
        launch(project.resolve("demo/src/a.rs"))
        pump()

        assertEquals(project, states.asked.first())
    }

    @Test
    fun `a folder is found through the manifest in it`() {
        states.current = CargoLoad.Loaded(workspace(), stale = false)
        val results = launch(project.resolve("demo"))
        pump()

        assertEquals("cargo test -p demo", assertIs<RustTestLaunch.Tests>(results.single()).request.label)
        assertEquals(project, states.asked.first())
    }

    @Test
    fun `a folder that is a package of its own is its own workspace root`() {
        Files.delete(project.resolve("Cargo.toml"))
        write("solo/Cargo.toml", "[package]\nname = \"solo\"\n")
        states.current = CargoLoad.Loaded(CargoWorkspace(project.resolve("solo"), emptyList()), stale = false)
        val results = launch(project.resolve("solo"))
        pump()

        assertEquals(project.resolve("solo"), states.asked.first())
        assertEquals("cargo test --workspace", assertIs<RustTestLaunch.Tests>(results.single()).request.label)
    }

    @Test
    fun `a path with no tests in it is a plain problem`() {
        states.current = CargoLoad.Loaded(workspace(), stale = false)
        val results = launch(write("demo/target/x.rs"))
        pump()

        assertEquals(RustTestLaunch.Problem("No tests here.", emptyList()), results.single())
    }

    @Test
    fun `a path with no manifest above it is a plain problem, without asking the session`() {
        Files.delete(project.resolve("Cargo.toml"))
        Files.delete(project.resolve("demo/Cargo.toml"))
        val results = launch(project.resolve("demo/src/a.rs"))
        pump()

        assertEquals(RustTestLaunch.Problem("No tests here.", emptyList()), results.single())
        assertEquals(emptyList(), states.asked)
    }

    @Test
    fun `without a project folder nothing can run`() {
        val results = launch(project.resolve("demo/src/a.rs"), tests().apply { projectFolder = { null } })
        pump()

        assertEquals(RustTestLaunch.Problem("No project folder is open.", emptyList()), results.single())
    }

    @Test
    fun `a stale workspace is loaded again and the run waits for it`() {
        states.current = CargoLoad.Loaded(workspace(), stale = true)
        val results = launch(project.resolve("demo/src/a.rs"))
        pump()

        assertEquals(listOf(project), states.loads)
        assertEquals(emptyList(), results)
        assertEquals(1, states.subscriptions)

        states.change(CargoLoad.Loaded(workspace(), stale = false))
        pump()

        assertEquals(1, results.size)
        assertIs<RustTestLaunch.Tests>(results.single())
        assertEquals(0, states.subscriptions)
    }

    @Test
    fun `a workspace that is saved again during the load is run as it is, not loaded in circles`() {
        states.current = CargoLoad.Loaded(workspace(), stale = true)
        states.whenLoading = { /* the state stays Loading until the change below */ }
        val results = launch(project.resolve("demo/src/a.rs"))
        pump()

        states.change(CargoLoad.Loaded(workspace(), stale = true))
        pump()

        assertEquals(1, states.loads.size)
        assertIs<RustTestLaunch.Tests>(results.single())
    }

    @Test
    fun `a workspace that is not loaded is loaded, and the run waits through Loading`() {
        val results = launch(project.resolve("demo/src/a.rs"))
        pump()

        assertEquals(listOf(project), states.loads)
        states.change(CargoLoad.Loading)
        pump()
        assertEquals(emptyList(), results)

        states.change(CargoLoad.Loaded(workspace(), stale = false))
        pump()
        assertIs<RustTestLaunch.Tests>(results.single())
        assertEquals(0, states.subscriptions)
    }

    @Test
    fun `a load that someone else started is waited for, not started again`() {
        states.current = CargoLoad.Loading
        val results = launch(project.resolve("demo/src/a.rs"))
        pump()

        assertEquals(emptyList(), states.loads)
        states.change(CargoLoad.Loaded(workspace(), stale = false))
        pump()
        assertIs<RustTestLaunch.Tests>(results.single())
    }

    @Test
    fun `a load that ended with a problem is that problem, whose Retry loads again`() {
        val results = launch(project.resolve("demo/src/a.rs"))
        pump()

        states.change(CargoLoad.Failed("bad manifest"))
        pump()

        assertEquals(
            RustTestLaunch.Problem("Could not load the packages: bad manifest", listOf(ProblemAction.RELOAD)),
            results.single(),
        )
        assertEquals(0, states.subscriptions)
    }

    @Test
    fun `a load that was cancelled is a problem whose Retry loads again`() {
        val results = launch(project.resolve("demo/src/a.rs"))
        pump()

        states.change(CargoLoad.NotLoaded)
        pump()

        assertEquals(
            RustTestLaunch.Problem("Could not load the packages: the load was stopped", listOf(ProblemAction.RELOAD)),
            results.single(),
        )
    }

    @Test
    fun `a launch that reloads loads a failed workspace again and runs once it loaded, a file's or a runnable's`() {
        states.current = CargoLoad.Failed("bad manifest")
        val results = mutableListOf<RustTestLaunch>()
        val test =
            runnable(
                RunnableKind.TEST,
                "tests::it_works",
                listOf("test", "--package", "demo", "--lib"),
                listOf("tests::it_works"),
            )

        tests().launchFor(project.resolve("demo/src/a.rs"), reload = true) { results += it }
        pump()
        tests().launchFor(project.resolve("demo/src/lib.rs"), test, reload = true) { results += it }
        pump()
        assertEquals(listOf(project, project), states.loads)
        assertEquals(emptyList(), results, "waiting for the loads")

        states.change(CargoLoad.Loaded(workspace(), stale = false))
        pump()
        assertEquals(2, results.filterIsInstance<RustTestLaunch.Tests>().size, "$results")
    }

    @Test
    fun `an untrusted folder, no cargo and a project outside the trust check are problems with their actions`() {
        fun problem(load: CargoLoad): RustTestLaunch {
            states.current = load
            val results = launch(project.resolve("demo/src/a.rs"))
            pump()
            return results.single()
        }

        assertEquals(
            RustTestLaunch.Problem("Cargo is off until the folder is trusted.", listOf(ProblemAction.REVIEW_TRUST)),
            problem(CargoLoad.Untrusted),
        )
        assertEquals(
            RustTestLaunch.Problem("No cargo found.", listOf(ProblemAction.INSTALL_RUST, ProblemAction.RETRY)),
            problem(CargoLoad.NoToolchain),
        )
        assertEquals(
            RustTestLaunch.Problem("This Cargo project is outside what the trust check covers.", emptyList()),
            problem(CargoLoad.OutsideCoverage),
        )
    }

    @Test
    fun `a load the session refuses as untrusted is the problem, with the review action`() {
        states.current = CargoLoad.NotLoaded
        val refused = launch(project.resolve("demo/src/a.rs"))
        pump()

        assertEquals(listOf(project), states.loads)
        states.change(CargoLoad.Untrusted)
        pump()

        assertEquals(
            RustTestLaunch.Problem("Cargo is off until the folder is trusted.", listOf(ProblemAction.REVIEW_TRUST)),
            refused.single(),
        )
    }

    @Test
    fun `later changes after the run was answered answer nothing again`() {
        states.current = CargoLoad.Loaded(workspace(), stale = true)
        val results = launch(project.resolve("demo/src/a.rs"))
        pump()
        val listeners = states.listeners.toList()
        states.change(CargoLoad.Loaded(workspace(), stale = false))
        pump()

        listeners.forEach { it() }
        states.change(CargoLoad.Untrusted)
        pump()

        assertEquals(1, results.size)
    }

    // launchFor(file, runnable)

    private fun runnable(
        kind: RunnableKind,
        name: String,
        cargoArgs: List<String>,
        executableArgs: List<String>,
        root: Path = project,
    ) = RustRunnable(kind, name, 1, 0..3, false, cargoArgs, executableArgs, root)

    @Test
    fun `a test runnable runs in its workspace once that is loaded`() {
        states.current = CargoLoad.Loaded(workspace(), stale = false)
        val results = mutableListOf<RustTestLaunch>()
        val test =
            runnable(
                RunnableKind.TEST,
                "tests::it_works",
                listOf("test", "--package", "demo", "--lib"),
                listOf("tests::it_works", "--exact", "--nocapture", "--include-ignored"),
            )

        tests().launchFor(project.resolve("demo/src/lib.rs"), test) { results += it }
        assertEquals(emptyList(), results)
        pump()

        val request = assertIs<RustTestLaunch.Tests>(results.single()).request
        assertEquals("cargo test --package demo --lib -- tests::it_works --exact --include-ignored", request.label)
        assertEquals(listOf(project), states.asked.distinct())
    }

    @Test
    fun `a benchmark runnable asks with the verb Run`() {
        states.current = CargoLoad.Loaded(workspace(), stale = false)
        val results = mutableListOf<RustTestLaunch>()
        val bench = runnable(RunnableKind.BENCH, "b", listOf("bench", "--package", "demo"), listOf("b", "--nocapture"))

        tests().launchFor(project.resolve("demo/src/lib.rs"), bench) { results += it }
        pump()

        assertEquals("Run", assertIs<RustTestLaunch.Tests>(results.single()).request.verb)
    }

    @Test
    fun `a runnable waits for its workspace like a path does`() {
        val results = mutableListOf<RustTestLaunch>()
        val test = runnable(RunnableKind.TEST, "t", listOf("test", "--package", "demo"), listOf("t"))

        tests().launchFor(project.resolve("demo/src/lib.rs"), test) { results += it }
        pump()
        assertEquals(listOf(project), states.loads)

        states.change(CargoLoad.Untrusted)
        pump()

        assertEquals(
            RustTestLaunch.Problem("Cargo is off until the folder is trusted.", listOf(ProblemAction.REVIEW_TRUST)),
            results.single(),
        )
    }

    @Test
    fun `a binary runs in a terminal in its workspace root, without waiting for the load`() {
        cargo = "/opt/my cargo/cargo"
        val results = mutableListOf<RustTestLaunch>()
        val binary =
            runnable(RunnableKind.BINARY, "demo", listOf("run", "--package", "demo", "--bin", "demo"), emptyList())

        tests().launchFor(project.resolve("demo/src/main.rs"), binary) { results += it }
        assertEquals(emptyList(), results)
        pump()

        assertEquals(
            RustTestLaunch.Terminal(
                project,
                "Run demo",
                "'/opt/my cargo/cargo' run --package demo --bin demo",
            ),
            results.single(),
        )
        assertEquals(emptyList(), states.asked)
    }

    @Test
    fun `the arguments of a binary follow a separator`() {
        val results = mutableListOf<RustTestLaunch>()
        val binary = runnable(RunnableKind.BINARY, "demo", listOf("run", "--package", "demo"), listOf("--flag", "x y"))

        tests().launchFor(project.resolve("demo/src/main.rs"), binary) { results += it }
        pump()

        assertEquals(
            "cargo run --package demo -- --flag 'x y'",
            assertIs<RustTestLaunch.Terminal>(results.single()).commandLine,
        )
    }

    // navigation

    @Test
    fun `a request reads the source of a test off the FX thread and opens it on it`() {
        states.current = CargoLoad.Loaded(workspace(), stale = false)
        val reads = mutableListOf<Runnable>()
        val tests = tests().apply { lookups = Executor { reads += it } }
        val results = mutableListOf<RustTestLaunch>()
        tests.launchFor(project.resolve("demo/src/a.rs")) { results += it }
        reads.toList().also { reads.clear() }.forEach { it.run() }
        pump()
        val navigate = assertIs<RustTestLaunch.Tests>(results.single()).request.navigate!!

        navigate(TestId("demo/unittests src/lib.rs", "a::b"))

        assertEquals(1, reads.size)
        assertEquals(emptyList(), opened)
        reads.single().run()
        assertEquals(emptyList(), opened)
        pump()
        assertEquals(listOf(project.resolve("demo/src/a.rs") to 1), opened)
    }

    @Test
    fun `a test that has no source opens nothing`() {
        states.current = CargoLoad.Loaded(workspace(), stale = false)
        val results = launch(project.resolve("demo/src/a.rs"))
        pump()

        assertIs<RustTestLaunch.Tests>(results.single()).request.navigate!!(TestId("gone/unittests src/lib.rs", "x"))
        pump()

        assertEquals(emptyList(), opened)
    }
}
