package dev.sluide.cargo.session

import dev.sluide.cargo.model.CargoMetadata
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

// The fake cargo is a POSIX shell script, as on Linux and macOS (CI runs both).
internal class CargoSessionLoadTest : CargoSessionFixture() {
    private fun fixture(name: String) =
        CargoSessionLoadTest::class.java
            .getResourceAsStream("/dev/sluide/cargo/model/$name")!!
            .use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun `a root nobody asked about is not loaded`() {
        script("exit 1")

        assertEquals(CargoLoad.NotLoaded, session().state(root("a")))
    }

    @Test
    fun `a load runs cargo metadata in the root and keeps the workspace`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val root = root("a")
        val session = session()

        session.load(root)

        val loaded = awaitLoaded(session, root)
        assertEquals(CargoLoad.Loaded(CargoMetadata.parse(fixture("ws.json")), stale = false), loaded)
        assertEquals(
            "metadata --no-deps --format-version 1 --manifest-path ${root.toRealPath()}/Cargo.toml",
            note("args").readText().trim(),
        )
        assertEquals(root.toRealPath().toString(), note("cwd").readText().trim())
    }

    @Test
    fun `cargo runs with the toolchain's environment, stdin closed`() {
        script(
            "echo \"\$FOO|\$PATH|\${HOME-unset}\" > \"\$N/env\"\n" +
                "if read -r line; then echo data > \"\$N/stdin\"; else echo eof > \"\$N/stdin\"; fi\n" +
                "cat \"\$FIXTURES/ws.json\"",
        )
        assumeTrue(System.getenv("HOME") != null)
        environment = mapOf("FOO" to "bar", "PATH" to "/usr/bin:/bin", "HOME" to null)
        val root = root("a")
        val session = session()

        session.load(root)

        awaitLoaded(session, root)
        assertEquals("bar|/usr/bin:/bin|unset", note("env").readText().trim())
        assertEquals("eof", note("stdin").readText().trim())
    }

    @Test
    fun `a running load is Loading and a second load of the root starts nothing`() {
        script("$WAIT_FOR_GATE\ncat \"\$FIXTURES/ws.json\"")
        val root = root("a")
        val session = session()

        session.load(root)
        awaitNote("calls")
        assertEquals(CargoLoad.Loading, session.state(root))
        session.load(root)
        session.load(root)
        openGate()

        awaitLoaded(session, root)
        assertEquals(1, calls())
        assertEquals(1, finds.get())
    }

    @Test
    fun `loading again after a load replaces it`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val root = root("a")
        val session = session()
        session.load(root)
        awaitLoaded(session, root)

        session.load(root)

        await("the second run") { calls() == 2 }
        awaitLoaded(session, root)
    }

    @Test
    fun `roots load one after the other, each with its own state`() {
        script("$WAIT_FOR_GATE\ncat \"\$FIXTURES/ws.json\"")
        val a = root("a")
        val b = root("b")
        val session = session()

        session.load(a)
        awaitNote("calls")
        session.load(b)

        assertEquals(CargoLoad.Loading, session.state(a))
        assertEquals(CargoLoad.Loading, session.state(b))
        openGate()
        awaitLoaded(session, a)
        awaitLoaded(session, b)
        assertEquals(2, calls())
    }

    @Test
    fun `a root is found by its real path`() {
        script("$WAIT_FOR_GATE\ncat \"\$FIXTURES/ws.json\"")
        val real = root("real")
        val link = Files.createSymbolicLink(project.resolve("link"), real)
        val session = session()

        session.load(link)
        awaitNote("calls")
        session.load(real)
        assertEquals(CargoLoad.Loading, session.state(real))
        openGate()

        awaitLoaded(session, link)
        assertEquals(session.state(real), session.state(link))
        assertEquals(1, calls())
    }

    @Test
    fun `a root outside the coverage is not loaded and nothing runs`() {
        script("cat \"\$FIXTURES/ws.json\"")
        covered = false
        allowed = false
        val root = root("a")
        val session = session()

        session.load(root)

        awaitState(session, root) { it == CargoLoad.OutsideCoverage }
        assertEquals(0, finds.get())
        assertEquals(0, calls())
    }

    @Test
    fun `an untrusted folder is not loaded and nothing runs`() {
        script("cat \"\$FIXTURES/ws.json\"")
        allowed = false
        val root = root("a")
        val session = session()

        session.load(root)

        awaitState(session, root) { it == CargoLoad.Untrusted }
        assertEquals(0, finds.get())
        assertEquals(0, calls())
    }

    @Test
    fun `a root found untrusted loads again when the trust changes to allowing cargo`() {
        script("cat \"\$FIXTURES/ws.json\"")
        allowed = false
        val root = root("a")
        val session = session()
        session.load(root)
        awaitState(session, root) { it == CargoLoad.Untrusted }
        val changes = AtomicInteger()
        session.onChange { changes.incrementAndGet() }

        allowed = true
        trustChanged()

        assertEquals(CargoLoad.NotLoaded, session.state(root))
        assertEquals(1, changes.get())
    }

    @Test
    fun `a root found untrusted stays so while the trust change does not allow cargo`() {
        script("cat \"\$FIXTURES/ws.json\"")
        allowed = false
        val root = root("a")
        val session = session()
        session.load(root)
        awaitState(session, root) { it == CargoLoad.Untrusted }
        val changes = AtomicInteger()
        session.onChange { changes.incrementAndGet() }

        trustChanged()

        assertEquals(CargoLoad.Untrusted, session.state(root))
        assertEquals(0, changes.get())
    }

    @Test
    fun `a trust change leaves the other states of the roots alone`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val root = root("a")
        val session = session()
        session.load(root)
        val loaded = awaitLoaded(session, root)
        val changes = AtomicInteger()
        session.onChange { changes.incrementAndGet() }

        trustChanged()

        assertEquals(loaded, session.state(root))
        assertEquals(0, changes.get(), "nothing was reset, so nobody is told")
    }

    @Test
    fun `the coverage is asked for the root and the window's folder as they are`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val asked = mutableListOf<Pair<Path, Path>>()
        val session =
            CargoSession({ null }, {}, { true }, { project }, { root, folder ->
                asked.add(root to folder)
                true
            }, 60.seconds)
        sessions += session
        val root = root("a")

        session.load(root)

        awaitState(session, root) { it == CargoLoad.NoToolchain }
        assertEquals(listOf(root.toAbsolutePath().normalize() to project), asked)
    }

    @Test
    fun `a window folder reached through a link covers its roots`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val root = root("a")
        val link = Files.createSymbolicLink(dir.resolve("link"), project)
        windowFolder = link
        val session = session(realCoverage = true)

        session.load(link.resolve("a"))

        awaitLoaded(session, link.resolve("a"))
        assertEquals(session.state(root), session.state(link.resolve("a")))
    }

    @Test
    fun `a root outside the window's folder is outside the coverage`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val outside = dir.resolve("elsewhere").createDirectories()
        outside.resolve("Cargo.toml").writeText("")
        val session = session(realCoverage = true)

        session.load(outside)

        awaitState(session, outside) { it == CargoLoad.OutsideCoverage }
        assertEquals(0, calls())
    }

    @Test
    fun `no folder open is Untrusted`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val session =
            CargoSession({ null }, {}, { true }, { null }, { _, _ -> true }, 60.seconds).also { sessions += it }
        val root = root("a")

        session.load(root)

        awaitState(session, root) { it == CargoLoad.Untrusted }
        assertEquals(0, calls())
    }

    @Test
    fun `no cargo found is NoToolchain, and Retry looks again`() {
        script("cat \"\$FIXTURES/ws.json\"")
        toolchainFound = false
        val a = root("a")
        val b = root("b")
        val session = session()
        session.load(a)
        awaitState(session, a) { it == CargoLoad.NoToolchain }
        toolchainFound = true
        session.load(b)
        awaitLoaded(session, b)
        val changes = mutableListOf<Unit>()
        session.onChange { changes += Unit }

        session.forgetToolchain()

        assertEquals(1, forgets.get())
        assertEquals(CargoLoad.NotLoaded, session.state(a))
        assertTrue(session.state(b) is CargoLoad.Loaded)
        assertEquals(1, changes.size)
    }

    @Test
    fun `a forget from elsewhere resets the roots without a cargo`() {
        script("cat \"\$FIXTURES/ws.json\"")
        toolchainFound = false
        val a = root("a")
        val session = session()
        session.load(a)
        awaitState(session, a) { it == CargoLoad.NoToolchain }
        val changes = mutableListOf<Unit>()
        session.onChange { changes += Unit }

        forget()

        assertEquals(CargoLoad.NotLoaded, session.state(a))
        assertEquals(1, changes.size)
    }

    @Test
    fun `a closed session ignores a forget from elsewhere`() {
        script("cat \"\$FIXTURES/ws.json\"")
        toolchainFound = false
        val a = root("a")
        val session = session()
        session.load(a)
        awaitState(session, a) { it == CargoLoad.NoToolchain }
        session.close()

        forget()

        assertEquals(CargoLoad.NoToolchain, session.state(a))
    }

    @Test
    fun `forgetting the toolchain tells nobody when no root lacks one`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val changes = mutableListOf<Unit>()
        session.onChange { changes += Unit }

        session.forgetToolchain()

        assertEquals(1, forgets.get())
        assertEquals(0, changes.size)
    }

    @Test
    fun `a failing cargo is Failed with the excerpt of its stderr`() {
        script("cat \"\$FIXTURES/broken.stderr\" >&2\nexit 101")
        val root = root("a")
        val session = session()

        session.load(root)

        val failed = awaitState(session, root) { it is CargoLoad.Failed }
        assertEquals(CargoLoad.Failed(fixture("broken.stderr").trimEnd()), failed)
    }

    @Test
    fun `a failing cargo without stderr says its exit code`() {
        script("exit 3")
        val root = root("a")
        val session = session()

        session.load(root)

        assertEquals(
            CargoLoad.Failed("cargo metadata failed with exit code 3"),
            awaitState(session, root) { it is CargoLoad.Failed },
        )
    }

    @Test
    fun `output that is no metadata is Failed with the parse message`() {
        script("echo 'not json'")
        val root = root("a")
        val session = session()

        session.load(root)

        val failed = awaitState(session, root) { it is CargoLoad.Failed } as CargoLoad.Failed
        assertTrue(failed.message.contains("not JSON"), failed.message)
    }

    @Test
    fun `output over 16 MiB is refused and cargo is killed`() {
        script("sleep 120 &\necho \$! > \"\$N/child.pid\"\nyes | head -c 17000000\nwait")
        val root = root("a")
        val session = session()

        session.load(root)

        val failed = awaitState(session, root) { it is CargoLoad.Failed } as CargoLoad.Failed
        assertTrue(failed.message.contains("16 MiB"), failed.message)
        awaitDead(pid("child.pid"))
    }

    @Test
    fun `a child that keeps the output open after cargo ended does not hold the load`() {
        // 0.3 s: the JDK's reader is then blocked in read, see docs/testing.md "Output held open by a left-behind process".
        script("cat \"\$FIXTURES/ws.json\"\n(sleep 120 & echo \$! > \"\$N/child.pid\")\nsleep 0.3")
        val root = root("a")
        val session = session()

        session.load(root)

        try {
            awaitLoaded(session, root)
        } finally {
            ProcessHandle.of(pid("child.pid")).ifPresent { it.destroyForcibly() }
        }
    }

    @Test
    fun `cargo is asked not to colour its output, whatever the project's config says`() {
        script("echo \"\$CARGO_TERM_COLOR\" > \"\$N/color\"\ncat \"\$FIXTURES/ws.json\"")
        environment = mapOf("PATH" to "/usr/bin:/bin", "CARGO_TERM_COLOR" to "always")
        val root = root("a")
        val session = session()

        session.load(root)

        awaitLoaded(session, root)
        assertEquals("never", note("color").readText().trim())
    }
}
