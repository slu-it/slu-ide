package dev.sluide.rusttests

import dev.sluide.cargo.model.CargoPackage
import dev.sluide.cargo.model.CargoTarget
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.model.TargetKind
import dev.sluide.testruns.TestEvent
import dev.sluide.testruns.TestId
import dev.sluide.testruns.WindowForm
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val RUNNING_DEMO =
    "     Running unittests src/lib.rs (target/debug/build/demo/c690dfa57eeedadf/out/demo-c690dfa57eeedadf)"

internal class RustTestCommandsTest {
    private val root = Path.of("/w")

    private fun runnable(
        kind: RunnableKind,
        name: String,
        cargoArgs: List<String>,
        executableArgs: List<String>,
    ) = RustRunnable(kind, name, 3, 2..9, false, cargoArgs, executableArgs, root)

    private val libArgs = listOf("test", "--package", "demo", "--lib")

    private fun command(runnable: RustRunnable) = assertNotNull(RustTestCommand.forRunnable(runnable))

    @Test
    fun `a test runs with no-fail-fast, rust-analyzer's filter and show-output in place of nocapture`() {
        val test =
            runnable(
                RunnableKind.TEST,
                "tests::it_works",
                libArgs,
                listOf("tests::it_works", "--exact", "--nocapture", "--include-ignored"),
            )

        val command = command(test)

        assertEquals(
            listOf(
                "test",
                "--no-fail-fast",
                "--package",
                "demo",
                "--lib",
                "--",
                "tests::it_works",
                "--exact",
                "--show-output",
                "--include-ignored",
            ),
            command.arguments,
        )
        assertEquals(
            "cargo test --package demo --lib -- tests::it_works --exact --include-ignored",
            command.label,
        )
        assertEquals("test", command.verb)
        assertTrue(!command.benchmark)
    }

    @Test
    fun `a module filter gets the module separator so that it matches the module and not its namesakes`() {
        val module = runnable(RunnableKind.MODULE, "a", libArgs, listOf("a", "--nocapture"))

        assertEquals(
            listOf("test", "--no-fail-fast", "--package", "demo", "--lib", "--", "a::", "--show-output"),
            command(module).arguments,
        )
        assertEquals("cargo test --package demo --lib -- a::", command(module).label)
    }

    @Test
    fun `a module filter that already ends in the separator keeps one`() {
        val module = runnable(RunnableKind.MODULE, "a::b", libArgs, listOf("a::b::", "--nocapture"))

        assertEquals(listOf("--", "a::b::", "--show-output"), command(module).arguments.takeLast(3))
    }

    @Test
    fun `the module of a crate root has an empty filter, which is dropped`() {
        val module = runnable(RunnableKind.MODULE, "", libArgs, listOf("", "--nocapture"))

        assertEquals(listOf("--", "--show-output"), command(module).arguments.takeLast(2))
        assertEquals("cargo test --package demo --lib", command(module).label)
    }

    @Test
    fun `a test named like a module filter keeps its name as it is`() {
        val test = runnable(RunnableKind.TEST, "a", libArgs, listOf("a", "--exact", "--nocapture"))

        assertEquals(listOf("--", "a", "--exact", "--show-output"), command(test).arguments.takeLast(4))
    }

    @Test
    fun `a doc test runs the doc tests of its package by name`() {
        val doc =
            runnable(
                RunnableKind.DOC_TEST,
                "add_one",
                listOf("test", "--doc", "--package", "demo"),
                listOf("add_one", "--nocapture"),
            )

        assertEquals(
            listOf("test", "--no-fail-fast", "--doc", "--package", "demo", "--", "add_one", "--show-output"),
            command(doc).arguments,
        )
    }

    @Test
    fun `a benchmark is cargo bench, shown with the verb Run`() {
        val bench =
            runnable(
                RunnableKind.BENCH,
                "bench_add",
                listOf("bench", "--package", "demo", "--bench", "bb"),
                listOf("bench_add", "--exact", "--nocapture"),
            )

        val command = command(bench)

        assertEquals(
            listOf(
                "bench",
                "--no-fail-fast",
                "--package",
                "demo",
                "--bench",
                "bb",
                "--",
                "bench_add",
                "--exact",
                "--show-output",
            ),
            command.arguments,
        )
        assertTrue(command.benchmark)
        assertEquals("cargo bench --package demo --bench bb -- bench_add --exact", command.label)
    }

    @Test
    fun `show-output is added when the arguments have neither it nor nocapture, and kept once when both are there`() {
        val neither = runnable(RunnableKind.TEST, "t", libArgs, listOf("t", "--exact"))
        val both = runnable(RunnableKind.TEST, "t", libArgs, listOf("t", "--show-output", "--nocapture"))
        val none = runnable(RunnableKind.TEST, "t", libArgs, emptyList())

        assertEquals(listOf("--", "t", "--exact", "--show-output"), command(neither).arguments.takeLast(4))
        assertEquals(listOf("--", "t", "--show-output"), command(both).arguments.takeLast(3))
        assertEquals(listOf("--", "--show-output"), command(none).arguments.takeLast(2))
    }

    @Test
    fun `a runnable without cargo arguments is a test of the whole workspace root`() {
        val bare = runnable(RunnableKind.TEST, "t", emptyList(), listOf("t"))

        assertEquals(listOf("test", "--no-fail-fast", "--", "t", "--show-output"), command(bare).arguments)
    }

    @Test
    fun `a binary has no test command`() {
        assertNull(RustTestCommand.forRunnable(runnable(RunnableKind.BINARY, "demo", listOf("run"), emptyList())))
    }

    @Test
    fun `a scope runs with no-fail-fast and its filter before show-output`() {
        val workspace = RustTestCommand.forScope(TestScope(listOf("--workspace")))
        val module = RustTestCommand.forScope(TestScope(listOf("-p", "demo", "--lib"), "a::b::"))

        assertEquals(
            listOf("test", "--no-fail-fast", "--workspace", "--", "--show-output"),
            workspace.arguments,
        )
        assertEquals("cargo test --workspace", workspace.label)
        assertEquals(
            listOf("test", "--no-fail-fast", "-p", "demo", "--lib", "--", "a::b::", "--show-output"),
            module.arguments,
        )
        assertEquals("cargo test -p demo --lib -- a::b::", module.label)
    }

    @Test
    fun `the failed tests run again by exact name, keeping the selection and the ignored flag`() {
        val test =
            command(
                runnable(
                    RunnableKind.TEST,
                    "t",
                    libArgs,
                    listOf("t", "--exact", "--nocapture", "--include-ignored"),
                ),
            )

        val again = test.rerunFailed(listOf("a::x", "b::y", "a::x"))

        assertEquals(
            listOf(
                "test",
                "--no-fail-fast",
                "--package",
                "demo",
                "--lib",
                "--",
                "a::x",
                "b::y",
                "--exact",
                "--include-ignored",
                "--show-output",
            ),
            again.arguments,
        )
        assertEquals("cargo test --package demo --lib -- a::x b::y --exact --include-ignored", again.label)
    }

    @Test
    fun `the failed tests of a scope run again without the ignored flag`() {
        val again = RustTestCommand.forScope(TestScope(listOf("-p", "demo"), "a::")).rerunFailed(listOf("a::x"))

        assertEquals(listOf("--", "a::x", "--exact", "--show-output"), again.arguments.takeLast(4))
    }

    @Test
    fun `a rerun of no failed tests is the command itself`() {
        val command = RustTestCommand.forScope(TestScope(listOf("-p", "demo")))

        assertEquals(command.arguments, command.rerunFailed(emptyList()).arguments)
    }

    @Test
    fun `a benchmark's failed tests run again as benchmarks`() {
        val bench =
            command(
                runnable(
                    RunnableKind.BENCH,
                    "b",
                    listOf("bench", "--package", "demo", "--bench", "bb"),
                    listOf("b", "--exact", "--nocapture"),
                ),
            )

        val again = bench.rerunFailed(listOf("b"))

        assertEquals("bench", again.verb)
        assertTrue(again.benchmark)
    }

    @Test
    fun `a run spans packages when it names several, by either spelling, or is the workspace of several`() {
        val two = workspace
        val one = CargoWorkspace(root, listOf(pkg("demo", lib("demo"))))

        fun spans(
            vararg selection: String,
            on: CargoWorkspace = two,
        ) = RustTestCommand.forScope(TestScope(selection.toList())).spansPackages(on)

        assertTrue(spans("-p", "a", "-p", "b"))
        assertTrue(spans("--package", "a", "--package", "b"))
        assertTrue(spans("-p", "a", "--package", "b"))
        assertFalse(spans("-p", "a"))
        assertFalse(spans("--package", "a", "--lib"))
        assertTrue(spans("--workspace"))
        assertTrue(spans("--all"))
        assertFalse(spans("--workspace", on = one))
        assertFalse(spans("--all", on = one))
        assertFalse(spans("--workspace", "-p", "a", on = one))
    }

    @Test
    fun `only the first argument of a module is its filter`() {
        val module = runnable(RunnableKind.MODULE, "a", libArgs, listOf("a", "--skip", "slow", "--nocapture"))
        val flagFirst = runnable(RunnableKind.MODULE, "a", libArgs, listOf("--include-ignored", "a", "--nocapture"))

        assertEquals(listOf("a::", "--skip", "slow", "--show-output"), command(module).executableArgs)
        assertEquals(listOf("--include-ignored", "a", "--show-output"), command(flagFirst).executableArgs)
    }

    // The request.

    private fun pkg(
        name: String,
        vararg targets: CargoTarget,
    ) = CargoPackage(name, "0.1.0", root.resolve(name).resolve("Cargo.toml"), targets.toList())

    private fun lib(name: String) = CargoTarget(name, TargetKind.LIB, root.resolve("$name/src/lib.rs"), emptyList())

    private val workspace =
        CargoWorkspace(
            root,
            listOf(
                pkg(
                    "demo",
                    lib("demo"),
                    CargoTarget("api", TargetKind.TEST, root.resolve("demo/tests/api.rs"), emptyList()),
                ),
                pkg("my-crate", lib("my_crate")),
            ),
        )

    private fun requests(
        cargo: String? = null,
        navigate: (TestId) -> Unit = {},
        workspace: CargoWorkspace = this.workspace,
    ) = RustTestRequests(workspace, WindowForm(workspace.root, workspace.root), cargo, navigate)

    private fun scope(
        vararg selection: String,
        filter: String? = null,
    ) = RustTestCommand.forScope(TestScope(selection.toList(), filter))

    @Test
    fun `a request runs the command in the workspace root without colors and asks about its unsaved files`() {
        val request = requests().request(scope("-p", "demo", "--lib", filter = "a::"))

        assertEquals("cargo test -p demo --lib -- a::", request.label)
        assertEquals(root, request.folder)
        assertEquals(root, request.unsavedRoot)
        assertEquals("cargo test --no-fail-fast -p demo --lib -- a:: --show-output", request.commandLine)
        assertEquals(mapOf("CARGO_TERM_COLOR" to "never"), request.environment)
        assertEquals("Test", request.verb)
    }

    @Test
    fun `a request quotes the glob of all integration tests`() {
        val request = requests().request(scope("-p", "demo", "--test", "*"))

        assertEquals("cargo test --no-fail-fast -p demo --test '*' -- --show-output", request.commandLine)
        assertEquals("cargo test -p demo --test '*'", request.label)
    }

    @Test
    fun `a request runs the cargo path it is given`() {
        val request = requests(cargo = "/opt/my cargo/bin/cargo").request(scope("--workspace"))

        assertTrue(request.commandLine.startsWith("'/opt/my cargo/bin/cargo' test --no-fail-fast --workspace"))
        assertEquals("cargo test --workspace", request.label)
    }

    @Test
    fun `a benchmark request asks its questions with the verb Run`() {
        val bench =
            command(
                runnable(
                    RunnableKind.BENCH,
                    "b",
                    listOf("bench", "--package", "demo", "--bench", "bb"),
                    listOf("b", "--exact", "--nocapture"),
                ),
            )

        assertEquals("Run", requests().request(bench).verb)
    }

    @Test
    fun `each run gets a new parser`() {
        val request = requests().request(scope("-p", "demo"))

        assertTrue(request.parser() !== request.parser())
    }

    @Test
    fun `a run of one package keeps cargo's labels, a run of several prefixes them with the package`() {
        val running = RUNNING_DEMO

        fun label(command: RustTestCommand) =
            (
                requests()
                    .request(command)
                    .parser()
                    .line(running)
                    .single() as TestEvent.SuiteStarted
            ).label

        assertEquals("unittests src/lib.rs", label(scope("-p", "demo")))
        assertEquals("demo: unittests src/lib.rs", label(scope("-p", "demo", "-p", "my-crate")))
        assertEquals("demo: unittests src/lib.rs", label(scope("--workspace")))
    }

    @Test
    fun `the workspace of one package has no package prefix`() {
        val single = CargoWorkspace(root, listOf(pkg("demo", lib("demo"))))
        val running = RUNNING_DEMO

        val started =
            requests(workspace = single)
                .request(scope("--workspace"))
                .parser()
                .line(running)
                .single()

        assertEquals("unittests src/lib.rs", (started as TestEvent.SuiteStarted).label)
    }

    @Test
    fun `doc tests belong to the package of a library of that crate name, not to a binary`() {
        val ws =
            CargoWorkspace(
                root,
                listOf(
                    pkg("a", lib("a"), CargoTarget("b_b", TargetKind.BIN, root.resolve("a/src/main.rs"), emptyList())),
                    pkg("pkg-b", CargoTarget("b-b", TargetKind.LIB, root.resolve("pkg-b/src/lib.rs"), emptyList())),
                ),
            )

        val started =
            requests(workspace = ws)
                .request(scope("--workspace"))
                .parser()
                .line("   Doc-tests b_b")
                .single()

        assertEquals("pkg-b/Doc-tests b_b", (started as TestEvent.SuiteStarted).suite)
    }

    @Test
    fun `the parser maps the crate names of the older executable layout to their packages`() {
        val parser = requests().request(scope("--workspace")).parser()

        val started =
            parser.line("     Running unittests src/lib.rs (target/debug/deps/my_crate-0123456789abcdef)").single()

        assertEquals("my-crate/unittests src/lib.rs", (started as TestEvent.SuiteStarted).suite)
    }

    @Test
    fun `the failed tests of a request run again by name, and that run can be run again`() {
        val request = requests().request(scope("-p", "demo", filter = "a::"))

        val again = assertNotNull(request.rerunFailed)(listOf(TestId("demo/unittests src/lib.rs", "a::x")))

        assertEquals("cargo test -p demo -- a::x --exact", again.label)
        assertEquals(
            "cargo test --no-fail-fast -p demo -- a::x --exact --show-output",
            again.commandLine,
        )
        assertNotNull(again.rerunFailed)
    }

    @Test
    fun `the navigation of a request is the one it was given`() {
        val seen = mutableListOf<TestId>()
        val request = requests(navigate = { seen += it }).request(scope("--workspace"))

        assertNotNull(request.navigate)(TestId("s", "n"))

        assertEquals(listOf(TestId("s", "n")), seen)
    }

    @Test
    fun `a path in the output resolves against the workspace root, then the package roots`(
        @TempDir dir: Path,
    ) {
        val files = dir.toRealPath()
        Files.createDirectories(files.resolve("demo/src"))
        Files.writeString(files.resolve("demo/src/lib.rs"), "")
        Files.createDirectories(files.resolve("src"))
        Files.writeString(files.resolve("src/lib.rs"), "")
        Files.createDirectories(files.resolve("demo/src/a"))
        Files.writeString(files.resolve("demo/src/a/only_in_package.rs"), "")
        val on =
            CargoWorkspace(
                files,
                listOf(CargoPackage("demo", "0.1.0", files.resolve("demo/Cargo.toml"), emptyList())),
            )
        val request = requests(workspace = on).request(scope("--workspace"))

        assertEquals(files.resolve("demo/src/lib.rs"), request.resolveLink("demo/src/lib.rs"))
        assertEquals(files.resolve("src/lib.rs"), request.resolveLink("src/lib.rs"))
        assertEquals(files.resolve("demo/src/a/only_in_package.rs"), request.resolveLink("src/a/only_in_package.rs"))
        assertEquals(files.resolve("demo/src/lib.rs"), request.resolveLink(files.resolve("demo/src/lib.rs").toString()))
    }

    @Test
    fun `a path in the output that is no file inside the workspace is no link`(
        @TempDir dir: Path,
    ) {
        val files = dir.toRealPath()
        val inside = files.resolve("ws")
        Files.createDirectories(inside.resolve("folder"))
        Files.writeString(files.resolve("outside.rs"), "")
        val on = CargoWorkspace(inside, emptyList())
        val request = requests(workspace = on).request(scope("--workspace"))

        assertNull(request.resolveLink("missing.rs"))
        assertNull(request.resolveLink("folder"))
        assertNull(request.resolveLink("../outside.rs"))
        assertNull(request.resolveLink(files.resolve("outside.rs").toString()))
        assertNull(request.resolveLink("bad\u0000name.rs"))
        assertNull(request.resolveLink(""))
    }
}
