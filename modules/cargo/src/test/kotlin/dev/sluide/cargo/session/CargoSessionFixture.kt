package dev.sluide.cargo.session

import dev.sluide.rustcommon.CargoCoverage
import dev.sluide.rustcommon.CargoToolchain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val WAIT_MILLIS = 30_000L

/**
 * A session over a fake `cargo`: a POSIX shell script in a temp folder that logs how it was called into `calls`, and
 * does what the test's [script] says. The fixtures are real `cargo metadata` recordings, so a script prints one with
 * `cat "$FIXTURES/ws.json"`.
 */
internal abstract class CargoSessionFixture {
    @TempDir
    lateinit var dir: Path

    protected val sessions = CopyOnWriteArrayList<CargoSession>()
    protected val finds = AtomicInteger()
    protected val forgets = AtomicInteger()

    private val forgetListeners = CopyOnWriteArrayList<() -> Unit>()

    /** What `CargoToolchains.onForget` does: the listener hears every [forget] until the handle is closed. */
    protected fun subscribeForget(listener: () -> Unit): AutoCloseable {
        forgetListeners += listener
        return AutoCloseable { forgetListeners -= listener }
    }

    private val trustListeners = CopyOnWriteArrayList<() -> Unit>()

    /** What the session's subscription to the project trust's state does: the listener hears every [trustChanged]. */
    protected fun subscribeTrust(listener: () -> Unit): AutoCloseable {
        trustListeners += listener
        return AutoCloseable { trustListeners -= listener }
    }

    /** The project trust's state changed (the test sets [allowed] first). */
    protected fun trustChanged() = trustListeners.forEach { it() }

    /** A forget of the cargo lookup, as `CargoToolchains.forget` does it: counted, and every listener hears it. */
    protected fun forget() {
        forgets.incrementAndGet()
        forgetListeners.forEach { it() }
    }

    @Volatile protected var allowed = true

    /** What the trust check's recheck answers, and how often the session asked it and plain [allowed]. */
    @Volatile protected var recheckAllowed = true
    protected val rechecks = AtomicInteger()
    protected val allowsCalls = AtomicInteger()

    @Volatile protected var covered = true

    @Volatile protected var toolchainFound = true

    protected var environment: Map<String, String?> = mapOf("PATH" to "/usr/bin:/bin")
    protected val cargo: Path get() = dir.resolve("bin/cargo")

    /**
     * The window's folder, reached through a link as macOS reaches every temp folder (`/var` is a link to
     * `/private/var`): the session compares real paths, and must do so also for files that do not exist.
     */
    protected val project: Path get() = dir.resolve("linked/project")

    @BeforeEach
    fun linkProjectFolder() {
        Files.createSymbolicLink(dir.resolve("linked"), dir.resolve("real").createDirectories())
    }

    /** What the fake cargo wrote: one line per start in `calls`, and the files its script makes. */
    protected fun note(name: String): Path = dir.resolve("notes/$name")

    @AfterEach
    fun closeSessions() {
        sessions.forEach { it.close() }
    }

    /** A Cargo root folder with a `Cargo.toml`. */
    protected fun root(name: String): Path =
        project.resolve(name).also {
            it.createDirectories()
            it.resolve("Cargo.toml").writeText("")
        }

    /**
     * Installs the fake cargo; its script runs [body] after noting the call. `$N` is the folder of the notes and
     * `$FIXTURES` the one of the recordings.
     */
    protected fun script(body: String) {
        dir.resolve("notes").createDirectories()
        val fixtures = dir.resolve("fixtures").createDirectories()
        for (name in listOf("ws.json", "single.json", "broken.stderr")) {
            CargoSessionFixture::class.java.getResourceAsStream("/dev/sluide/cargo/model/$name")!!.use {
                Files.write(fixtures.resolve(name), it.readBytes())
            }
        }
        dir.resolve("bin").createDirectories()
        cargo.writeText(
            "#!/bin/sh\nN='${note("")}'\nFIXTURES='$fixtures'\n" +
                "echo \"\$@\" > \"\$N/args\"\npwd > \"\$N/cwd\"\necho x >> \"\$N/calls\"\n" + body + "\n",
        )
        cargo.toFile().setExecutable(true)
    }

    /** The folder the session takes for the window's; `null` is no folder open. */
    @Volatile protected var windowFolder: Path? = null

    /** [covered] stands in for the real coverage unless [realCoverage]. */
    protected fun session(
        timeout: Duration = 60.seconds,
        realCoverage: Boolean = false,
    ): CargoSession =
        CargoSession(
            {
                finds.incrementAndGet()
                if (toolchainFound) CargoToolchain(cargo, environment) else null
            },
            { forget() },
            {
                allowsCalls.incrementAndGet()
                allowed
            },
            { windowFolder ?: project },
            if (realCoverage) CargoCoverage::covers else { _, _ -> covered },
            timeout,
            ::subscribeForget,
            {
                rechecks.incrementAndGet()
                recheckAllowed
            },
            ::subscribeTrust,
        ).also { sessions += it }

    /** A run of the fake cargo itself, as the session starts it but with [arguments] of the test's choosing. */
    protected fun process(timeout: Duration = 60.seconds) =
        CargoProcess(listOf(cargo.toString()), dir, environment, timeout)

    protected fun calls(): Int =
        note("calls")
            .takeIf { it.exists() }
            ?.readText()
            ?.lines()
            ?.count { it.isNotEmpty() } ?: 0

    /** Waits until [condition] holds. */
    protected fun await(
        what: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + WAIT_MILLIS * 1_000_000
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    protected fun awaitState(
        session: CargoSession,
        root: Path,
        condition: (CargoLoad) -> Boolean,
    ): CargoLoad {
        await("a state of $root, now ${session.state(root)}") { condition(session.state(root)) }
        return session.state(root)
    }

    protected fun awaitLoaded(
        session: CargoSession,
        root: Path,
    ): CargoLoad.Loaded = awaitState(session, root) { it is CargoLoad.Loaded } as CargoLoad.Loaded

    protected fun awaitNote(name: String) = await("the note $name") { note(name).exists() }

    /** The process id the script noted in [name]. */
    protected fun pid(name: String): Long {
        awaitNote(name)
        await("a complete $name") { note(name).readText().isNotBlank() }
        return note(name).readText().trim().toLong()
    }

    protected fun awaitDead(pid: Long) {
        await("process $pid to end") {
            ProcessHandle
                .of(pid)
                .map { it.isAlive }
                .orElse(false)
                .not()
        }
    }

    /** Lets a script waiting for the gate go on. */
    protected fun openGate() {
        note("gate").writeText("")
    }

    protected companion object {
        /** Shell lines that wait until the test opens the gate. */
        const val WAIT_FOR_GATE = "while [ ! -f \"\$N/gate\" ]; do sleep 0.05; done"

        /** Shell lines that start a long-lived child of the script, note its pid and wait for it. */
        const val SLEEPING_CHILD =
            "sleep 120 &\necho \$! > \"\$N/child.pid.tmp\"\nmv \"\$N/child.pid.tmp\" \"\$N/child.pid\"\nwait"
    }
}
