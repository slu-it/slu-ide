package dev.sluide.rusttests

import dev.sluide.cargo.model.CargoPackage
import dev.sluide.cargo.model.CargoTarget
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.model.TargetKind
import dev.sluide.cargo.session.CargoLoad
import dev.sluide.testruns.TestId
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The project is opened through a link (macOS: any project under `/tmp`), so the window's paths differ from the real
 * ones that `cargo metadata` prints: whatever a request hands to the window comes back in the window's form.
 */
internal class RustTestsRealPathsTest {
    @TempDir
    lateinit var tmp: Path

    /** The window's project folder: a link to [real]. */
    private lateinit var linked: Path
    private lateinit var real: Path

    private val loaded = mutableListOf<Path>()
    private val queue = mutableListOf<Runnable>()
    private val opened = mutableListOf<Pair<Path, Int>>()

    private val states =
        object : CargoStates {
            override fun state(root: Path): CargoLoad = CargoLoad.Loaded(workspace(), stale = false)

            override fun load(root: Path) {
                loaded.add(root)
            }

            override fun onChange(listener: () -> Unit) = AutoCloseable {}
        }

    @BeforeTest
    fun layout() {
        real = tmp.toRealPath().resolve("real/project")
        write("Cargo.toml", "[workspace]\nmembers = [\"demo\"]\n")
        write("demo/Cargo.toml", "[package]\nname = \"demo\"\n")
        write("demo/src/lib.rs", "fn a() {}\n#[cfg(test)]\nmod tests {\n    fn it_works() {}\n}\n")
        write("demo/src/a.rs", "fn b() {}")
        linked = Files.createSymbolicLink(tmp.toRealPath().resolve("link"), real)
    }

    private fun write(
        relative: String,
        text: String,
    ) {
        val file = real.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    /** What cargo prints: real paths. */
    private fun workspace() =
        CargoWorkspace(
            real,
            listOf(
                CargoPackage(
                    "demo",
                    "0.1.0",
                    real.resolve("demo/Cargo.toml"),
                    listOf(CargoTarget("demo", TargetKind.LIB, real.resolve("demo/src/lib.rs"), emptyList())),
                ),
            ),
        )

    private var lookups = Executor { it.run() }

    private fun tests() =
        RustTests(states, { null }, { file, line -> opened += file to line }).apply {
            projectFolder = { linked }
            lookups = Executor { this@RustTestsRealPathsTest.lookups.execute(it) }
            dispatch = { queue += it }
        }

    private fun pump() {
        while (queue.isNotEmpty()) queue.removeFirst().run()
    }

    private fun testsLaunch(): RustTestLaunch.Tests {
        val results = mutableListOf<RustTestLaunch>()
        tests().launchFor(linked.resolve("demo/src/lib.rs")) { results += it }
        pump()
        return assertIs<RustTestLaunch.Tests>(results.single())
    }

    @Test
    fun `a run of a path hands the window its folder and unsaved root in the window's form`() {
        val request = testsLaunch().request

        assertEquals(linked, request.folder)
        assertEquals(linked, request.unsavedRoot)
    }

    @Test
    fun `a link of the output resolves to the file in the window's form`() {
        val request = testsLaunch().request

        assertEquals(linked.resolve("demo/src/a.rs"), request.resolveLink("demo/src/a.rs"))
        assertEquals(linked.resolve("demo/src/a.rs"), request.resolveLink(real.resolve("demo/src/a.rs").toString()))
    }

    @Test
    fun `navigating to a test opens its file in the window's form`() {
        val request = testsLaunch().request

        request.navigate!!(TestId("demo/unittests src/lib.rs", "tests::it_works"))
        pump()

        assertEquals(listOf(linked.resolve("demo/src/lib.rs") to 4), opened)
    }

    private fun runnable(
        kind: RunnableKind,
        cargoArgs: List<String>,
        root: Path,
    ) = RustRunnable(kind, "tests::it_works", 1, 0..3, false, cargoArgs, emptyList(), root)

    @Test
    fun `a runnable whose workspace root rust-analyzer gave as a real path runs in the window's folder`() {
        val results = mutableListOf<RustTestLaunch>()
        val test = runnable(RunnableKind.TEST, listOf("test", "--package", "demo", "--lib"), real)

        tests().launchFor(linked.resolve("demo/src/lib.rs"), test) { results += it }
        pump()

        val request = assertIs<RustTestLaunch.Tests>(results.single()).request
        assertEquals(linked, request.folder)
        assertEquals(linked, request.unsavedRoot)
    }

    @Test
    fun `a binary runnable opens its terminal in the window's folder`() {
        val results = mutableListOf<RustTestLaunch>()
        val binary = runnable(RunnableKind.BINARY, listOf("run", "--package", "demo"), real)

        tests().launchFor(linked.resolve("demo/src/lib.rs"), binary) { results += it }
        pump()

        assertEquals(linked, assertIs<RustTestLaunch.Terminal>(results.single()).folder)
    }

    @Test
    fun `a runnable root that is already the window's form stays`() {
        val results = mutableListOf<RustTestLaunch>()
        val test = runnable(RunnableKind.TEST, listOf("test", "--package", "demo", "--lib"), linked)

        tests().launchFor(linked.resolve("demo/src/lib.rs"), test) { results += it }
        pump()

        assertEquals(linked, assertIs<RustTestLaunch.Tests>(results.single()).request.folder)
    }

    @Test
    fun `a runnable root that does not hold the file is taken as given`() {
        val elsewhere = Files.createDirectories(tmp.toRealPath().resolve("elsewhere"))
        val results = mutableListOf<RustTestLaunch>()
        val binary = runnable(RunnableKind.BINARY, listOf("run"), elsewhere)

        tests().launchFor(linked.resolve("demo/src/lib.rs"), binary) { results += it }
        pump()

        assertEquals(elsewhere, assertIs<RustTestLaunch.Terminal>(results.single()).folder)
    }

    @Test
    fun `the root of a runnable is mapped on the lookup executor, not on the calling thread`() {
        val lookupQueue = mutableListOf<Runnable>()
        lookups = Executor { lookupQueue += it }
        val results = mutableListOf<RustTestLaunch>()
        val binary = runnable(RunnableKind.BINARY, listOf("run"), real)

        tests().launchFor(linked.resolve("demo/src/lib.rs"), binary) { results += it }

        assertEquals(1, lookupQueue.size, "the mapping waits for the executor")
        assertEquals(0, queue.size)
        lookupQueue.single().run()
        pump()
        assertEquals(linked, assertIs<RustTestLaunch.Terminal>(results.single()).folder)
    }
}
