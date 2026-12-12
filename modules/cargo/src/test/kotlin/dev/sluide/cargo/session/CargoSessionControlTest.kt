package dev.sluide.cargo.session

import dev.sluide.rustcommon.CargoToolchain
import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

// The fake cargo is a POSIX shell script, as on Linux and macOS (CI runs both).
internal class CargoSessionControlTest : CargoSessionFixture() {
    private fun loadedRoot(session: CargoSession): Path {
        val root = root("a")
        session.load(root)
        awaitLoaded(session, root)
        return root
    }

    @Test
    fun `cancel stops a running load, kills cargo and its child and leaves NotLoaded`() {
        script(SLEEPING_CHILD)
        val root = root("a")
        val session = session()
        session.load(root)
        val child = pid("child.pid")

        session.cancel(root)

        assertEquals(CargoLoad.NotLoaded, session.state(root))
        awaitDead(child)
    }

    @Test
    fun `cancelling the reload of a loaded root brings back the loaded state`() {
        script("if [ -f \"\$N/again\" ]; then $SLEEPING_CHILD; fi\ncat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)
        val before = session.state(root)
        note("again").writeText("")
        note("child.pid").toFile().delete()

        val changes = AtomicInteger()
        session.onChange { changes.incrementAndGet() }

        session.load(root)
        pid("child.pid")
        assertEquals(CargoLoad.Loading, session.state(root))
        val beforeCancel = changes.get()
        session.cancel(root)

        assertEquals(before, session.state(root))
        assertEquals(beforeCancel + 1, changes.get())
        // The session's thread has ended the cancelled run when it has loaded another root; it changed nothing.
        val other = root("other")
        note("again").toFile().delete()
        session.load(other)
        awaitLoaded(session, other)
        assertEquals(before, session.state(root))
    }

    @Test
    fun `after a cancel the child is dead and the root loads again`() {
        script("if [ ! -f \"\$N/gate\" ]; then $SLEEPING_CHILD; fi\ncat \"\$FIXTURES/ws.json\"")
        val root = root("a")
        val session = session()
        session.load(root)
        awaitDead(pid("child.pid").also { session.cancel(root) })
        openGate()

        session.load(root)

        awaitLoaded(session, root)
        assertEquals(2, calls())
    }

    @Test
    fun `cancel of a root that does not load changes nothing and tells nobody`() {
        script("exit 1")
        val session = session()
        val changes = AtomicInteger()
        session.onChange { changes.incrementAndGet() }

        session.cancel(root("a"))

        assertEquals(0, changes.get())
    }

    @Test
    fun `cancel while cargo is still being found leaves NotLoaded and the late answer unused`() {
        script("exit 1")
        val release = CountDownLatch(1)
        val asked = CountDownLatch(1)
        val session =
            CargoSession(
                {
                    asked.countDown()
                    release.await(30, TimeUnit.SECONDS)
                    CargoToolchain(cargo, environment)
                },
                {},
                { true },
                { project },
                { _, _ -> true },
                60.seconds,
            )
        sessions += session
        val root = root("a")

        session.load(root)
        assertTrue(asked.await(30, TimeUnit.SECONDS))
        session.cancel(root)
        release.countDown()

        assertEquals(CargoLoad.NotLoaded, session.state(root))
        session.load(root)
        awaitState(session, root) { it is CargoLoad.Failed }
        assertEquals(1, calls())
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["Cargo.toml", "sub/Cargo.toml", ".cargo/config.toml", ".cargo/config", "sub/.cargo/config.toml"],
    )
    fun `a Cargo manifest or config under a loaded root makes it stale, without loading again`(saved: String) {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)
        val workspace = (session.state(root) as CargoLoad.Loaded).workspace
        val changes = AtomicInteger()
        session.onChange { changes.incrementAndGet() }

        session.fileSaved(root.resolve(saved))

        assertEquals(CargoLoad.Loaded(workspace, stale = true), session.state(root))
        assertEquals(1, changes.get())
        assertEquals(1, calls())
    }

    @ParameterizedTest
    @ValueSource(strings = ["rust-toolchain", "rust-toolchain.toml", "sub/rust-toolchain.toml"])
    fun `a rust-toolchain file under a loaded root makes it stale`(saved: String) {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)

        session.fileSaved(root.resolve(saved))

        assertTrue((session.state(root) as CargoLoad.Loaded).stale)
    }

    @ParameterizedTest
    @ValueSource(strings = [".cargo/config.toml", ".cargo/config", "rust-toolchain", "rust-toolchain.toml"])
    fun `a config or toolchain file in a folder above a loaded root, inside the project folder, makes it stale`(
        saved: String,
    ) {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)

        session.fileSaved(project.resolve(saved))

        assertTrue((session.state(root) as CargoLoad.Loaded).stale)
    }

    @Test
    fun `a cargo config above the project folder, or in a folder that is no ancestor, leaves a loaded root fresh`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)

        session.fileSaved(dir.resolve(".cargo/config.toml"))
        session.fileSaved(project.resolve("b/.cargo/config.toml"))
        session.fileSaved(project.resolve("b/rust-toolchain.toml"))

        assertEquals(false, (session.state(root) as CargoLoad.Loaded).stale)
    }

    @Test
    fun `the load after a save asks the trust check again, and a refusal ends it Untrusted without running cargo`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)
        session.fileSaved(root.resolve(".cargo/config.toml"))
        recheckAllowed = false

        session.load(root)

        awaitState(session, root) { it == CargoLoad.Untrusted }
        assertEquals(1, rechecks.get())
        assertEquals(1, calls())
    }

    @Test
    fun `the load after a save loads when the trust check still allows it, and later loads ask plain allows again`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)
        assertEquals(0, rechecks.get())
        assertEquals(1, allowsCalls.get())
        session.fileSaved(root.resolve("Cargo.toml"))

        session.load(root)
        await("the reload") { calls() == 2 && (session.state(root) as? CargoLoad.Loaded)?.stale == false }
        session.load(root)
        await("the next reload") { calls() == 3 && session.state(root) is CargoLoad.Loaded }

        assertEquals(1, rechecks.get())
        assertEquals(2, allowsCalls.get())
    }

    @Test
    fun `a load cancelled after its recheck ran leaves nothing to check again`() {
        script("if [ -f \"\$N/again\" ]; then $WAIT_FOR_GATE; fi\ncat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)
        note("again").writeText("")
        session.fileSaved(root.resolve("Cargo.toml"))
        session.load(root)
        await("the reload to run") { calls() == 2 }
        session.cancel(root)

        openGate()
        session.load(root)

        await("the load after the cancel") { (session.state(root) as? CargoLoad.Loaded)?.stale == false }
        assertEquals(1, rechecks.get())
        assertEquals(2, allowsCalls.get())
    }

    @Test
    fun `a load cancelled without a save does not make the next one ask the trust check again`() {
        script("if [ -f \"\$N/again\" ]; then $WAIT_FOR_GATE; fi\ncat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)
        note("again").writeText("")
        session.load(root)
        await("the reload to run") { calls() == 2 }
        session.cancel(root)

        openGate()
        session.load(root)

        await("the load after the cancel") { calls() == 3 && session.state(root) is CargoLoad.Loaded }
        assertEquals(0, rechecks.get())
    }

    @Test
    fun `a failed root that had a Cargo file saved rechecks at its next load, and a refusal means cargo never runs`() {
        script("echo broken >&2\nexit 101")
        val session = session()
        val root = root("a")
        session.load(root)
        awaitState(session, root) { it is CargoLoad.Failed }
        session.fileSaved(root.resolve(".cargo/config.toml"))
        recheckAllowed = false

        session.load(root)

        awaitState(session, root) { it == CargoLoad.Untrusted }
        assertEquals(1, rechecks.get())
        assertEquals(1, calls())
        // The flag is spent by the recheck, whatever it answered.
        session.load(root)
        await("the next load") { allowsCalls.get() == 2 }
        assertEquals(1, rechecks.get())
    }

    @Test
    fun `a save with no root loaded yet makes the first load recheck`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = root("a")
        session.fileSaved(root.resolve("Cargo.toml"))
        recheckAllowed = false

        session.load(root)

        awaitState(session, root) { it == CargoLoad.Untrusted }
        assertEquals(1, rechecks.get())
        assertEquals(0, allowsCalls.get())
        assertEquals(0, calls())
    }

    @Test
    fun `a root without cargo that had a config saved rechecks when it loads after a forget`() {
        script("cat \"\$FIXTURES/ws.json\"")
        toolchainFound = false
        val session = session()
        val root = root("a")
        session.load(root)
        awaitState(session, root) { it == CargoLoad.NoToolchain }
        session.fileSaved(root.resolve(".cargo/config.toml"))
        toolchainFound = true

        forget()
        session.load(root)

        awaitLoaded(session, root)
        assertEquals(1, rechecks.get())
    }

    @Test
    fun `a config saved while the recheck runs is asked about before cargo runs`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val root = root("a")
        val rechecked = AtomicInteger()
        lateinit var session: CargoSession
        session =
            CargoSession(
                { CargoToolchain(cargo, environment) },
                {},
                { true },
                { project },
                { _, _ -> true },
                60.seconds,
                ::subscribeForget,
                {
                    // The first recheck's walk does not see the file saved meanwhile.
                    if (rechecked.incrementAndGet() == 1) session.fileSaved(root.resolve(".cargo/config.toml"))
                    true
                },
            ).also { sessions += it }
        session.fileSaved(root.resolve("Cargo.toml"))

        session.load(root)

        awaitLoaded(session, root)
        assertEquals(2, rechecked.get())
    }

    @Test
    fun `a Cargo file saved outside the window's folder asks nothing again`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = root("a")

        session.fileSaved(dir.resolve(".cargo/config.toml"))
        session.load(root)

        awaitLoaded(session, root)
        assertEquals(0, rechecks.get())
    }

    @Test
    fun `a forget while cargo is being found does not leave the root without cargo`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val asked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val answers = AtomicInteger()
        val session =
            CargoSession(
                {
                    if (answers.incrementAndGet() == 1) {
                        asked.countDown()
                        release.await(30, TimeUnit.SECONDS)
                        null
                    } else {
                        CargoToolchain(cargo, environment)
                    }
                },
                {},
                { true },
                { project },
                { _, _ -> true },
                60.seconds,
                ::subscribeForget,
            ).also { sessions += it }
        val root = root("a")
        session.load(root)
        assertTrue(asked.await(30, TimeUnit.SECONDS))

        forget()
        release.countDown()

        awaitLoaded(session, root)
        assertEquals(2, answers.get())
    }

    @Test
    fun `a save while a load runs makes the next load ask the trust check again`() {
        script("$WAIT_FOR_GATE\ncat \"\$FIXTURES/ws.json\"")
        val root = root("a")
        val session = session()
        session.load(root)
        awaitNote("calls")
        session.fileSaved(root.resolve("Cargo.toml"))
        openGate()
        assertTrue(awaitLoaded(session, root).stale)

        session.load(root)

        await("the second load") { calls() == 2 && (session.state(root) as? CargoLoad.Loaded)?.stale == false }
        assertEquals(1, rechecks.get())
    }

    @Test
    fun `without a window folder a config above a root marks nothing, one under it still does`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val folderClosed = AtomicBoolean()
        val session =
            CargoSession(
                { CargoToolchain(cargo, environment) },
                {},
                { true },
                { if (folderClosed.get()) null else project },
                { _, _ -> true },
                60.seconds,
            ).also { sessions += it }
        val root = loadedRoot(session)
        folderClosed.set(true)

        session.fileSaved(project.resolve(".cargo/config.toml"))
        assertEquals(false, (session.state(root) as CargoLoad.Loaded).stale)

        session.fileSaved(root.resolve(".cargo/config.toml"))
        assertTrue((session.state(root) as CargoLoad.Loaded).stale)
    }

    @Test
    fun `saving anything else, or a file outside the root, leaves a loaded root fresh`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)
        val changes = AtomicInteger()
        session.onChange { changes.incrementAndGet() }

        for (path in listOf(
            root.resolve("src/main.rs"),
            root.resolve("Cargo.lock"),
            root.resolve("config.toml"),
            root.resolve(".cargo/credentials.toml"),
            root.resolve("sub/config.toml"),
            root.resolve("Cargo.toml.bak"),
            project.resolve("b/Cargo.toml"),
            project.resolve("Cargo.toml"),
            project.resolve("a-other/Cargo.toml"),
            project.resolve("a-other/.cargo/config.toml"),
            // Above every folder of the window: a config of the file system's root is no part of the project.
            Path.of("/.cargo/config.toml"),
            Path.of("/rust-toolchain.toml"),
        )) {
            session.fileSaved(path)
        }

        assertEquals(false, (session.state(root) as CargoLoad.Loaded).stale)
        assertEquals(0, changes.get())
    }

    @Test
    fun `saving a second time tells nobody again, and loading again clears the mark`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)
        val changes = AtomicInteger()
        session.onChange { changes.incrementAndGet() }

        session.fileSaved(root.resolve("Cargo.toml"))
        session.fileSaved(root.resolve("Cargo.toml"))
        assertEquals(1, changes.get())
        session.load(root)

        await("a fresh load") { (session.state(root) as? CargoLoad.Loaded)?.stale == false && calls() == 2 }
    }

    @Test
    fun `saving a Cargo file of a root that is not loaded does nothing`() {
        script("exit 1")
        val session = session()
        val failed = root("failed")
        session.load(failed)
        val failure = awaitState(session, failed) { it is CargoLoad.Failed }
        val never = root("never")
        val changes = AtomicInteger()
        session.onChange { changes.incrementAndGet() }

        session.fileSaved(failed.resolve("Cargo.toml"))
        session.fileSaved(never.resolve("Cargo.toml"))
        session.fileSaved(Path.of("/"))

        assertEquals(failure, session.state(failed))
        assertEquals(CargoLoad.NotLoaded, session.state(never))
        assertEquals(0, changes.get())
    }

    @Test
    fun `cargo failing to be found by an exception is Failed`() {
        script("exit 1")
        val failures = mutableListOf(IllegalStateException("boom"), IllegalStateException())
        val session =
            CargoSession({ throw failures.removeFirst() }, {}, { true }, { project }, { _, _ -> true }, 60.seconds)
        sessions += session
        val a = root("a")
        val b = root("b")

        session.load(a)
        awaitState(session, a) { it is CargoLoad.Failed }
        session.load(b)
        awaitState(session, b) { it is CargoLoad.Failed }

        assertEquals(CargoLoad.Failed("Unexpected error: boom"), session.state(a))
        assertEquals(CargoLoad.Failed("Unexpected error: IllegalStateException"), session.state(b))
    }

    @Test
    fun `the listener hears about every change, on the thread that changed it, until its handle is closed`() {
        script("cat \"\$FIXTURES/ws.json\"")
        val session = session()
        val threads = CopyOnWriteArrayList<String>()
        val handle = session.onChange { threads += Thread.currentThread().name }
        val root = root("a")

        session.load(root)
        awaitLoaded(session, root)

        await("both changes") { threads.size >= 2 }
        // The Loading mark is the caller's change, the end of the load the session's thread's.
        assertEquals(Thread.currentThread().name, threads.first())
        assertEquals("Cargo", threads.last())
        handle.close()
        val heard = threads.size
        session.fileSaved(root.resolve("Cargo.toml"))
        assertEquals(heard, threads.size)
        assertNotEquals(CargoLoad.NotLoaded, session.state(root))
    }

    @Test
    fun `close kills a running load, resets its root and ignores later loads`() {
        script(SLEEPING_CHILD)
        val root = root("a")
        val session = session()
        session.load(root)
        val child = pid("child.pid")

        session.close()

        awaitDead(child)
        assertEquals(CargoLoad.NotLoaded, session.state(root))
        session.load(root("b"))
        assertEquals(CargoLoad.NotLoaded, session.state(root("b")))
        assertEquals(1, calls())
    }

    @Test
    fun `close interrupts the session's thread while it looks for cargo`() {
        script("exit 1")
        val interrupted = CountDownLatch(1)
        val asked = CountDownLatch(1)
        val session =
            CargoSession(
                {
                    asked.countDown()
                    try {
                        // Blocks until close() interrupts the thread.
                        Thread.sleep(60_000)
                    } catch (_: InterruptedException) {
                        interrupted.countDown()
                    }
                    null
                },
                {},
                { true },
                { project },
                { _, _ -> true },
                60.seconds,
            )
        sessions += session
        session.load(root("a"))
        assertTrue(asked.await(30, TimeUnit.SECONDS))

        session.close()

        assertTrue(interrupted.await(30, TimeUnit.SECONDS))
    }

    @Test
    fun `after close nobody is told of anything`() {
        script("exit 1")
        toolchainFound = false
        val root = root("a")
        val session = session()
        session.load(root)
        awaitState(session, root) { it == CargoLoad.NoToolchain }
        val changes = AtomicInteger()
        session.onChange { changes.incrementAndGet() }

        session.close()
        session.forgetToolchain()

        assertEquals(0, changes.get())
    }

    @Test
    fun `a save while a reload runs is not lost when the reload is cancelled`() {
        script("if [ -f \"\$N/again\" ]; then $WAIT_FOR_GATE; fi\ncat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)
        val workspace = (session.state(root) as CargoLoad.Loaded).workspace
        note("again").writeText("")
        session.load(root)
        await("the reload") { calls() == 2 }

        session.fileSaved(root.resolve("Cargo.toml"))
        session.cancel(root)

        assertEquals(CargoLoad.Loaded(workspace, stale = true), session.state(root))
    }

    @Test
    fun `a load that ends after a save is stale`() {
        script("$WAIT_FOR_GATE\ncat \"\$FIXTURES/ws.json\"")
        val root = root("a")
        val session = session()
        session.load(root)
        awaitNote("calls")

        session.fileSaved(root.resolve(".cargo/config.toml"))
        session.fileSaved(root.resolve("src/main.rs"))
        openGate()

        assertTrue(awaitLoaded(session, root).stale)
    }

    @Test
    fun `a load that ends after only unrelated saves is fresh`() {
        script("$WAIT_FOR_GATE\ncat \"\$FIXTURES/ws.json\"")
        val root = root("a")
        val other = root("b")
        val session = session()
        session.load(root)
        awaitNote("calls")

        session.fileSaved(root.resolve("src/main.rs"))
        session.fileSaved(other.resolve("Cargo.toml"))
        openGate()

        assertEquals(false, awaitLoaded(session, root).stale)
    }

    @Test
    fun `a load that fails after a save is Failed, not stale`() {
        script("$WAIT_FOR_GATE\necho 'error: broken' >&2\nexit 101")
        val root = root("a")
        val session = session()
        session.load(root)
        awaitNote("calls")

        session.fileSaved(root.resolve("Cargo.toml"))
        openGate()

        assertEquals(CargoLoad.Failed("error: broken"), awaitState(session, root) { it is CargoLoad.Failed })
    }

    @Test
    fun `cancelling a first load after a save leaves the root not loaded`() {
        script(SLEEPING_CHILD)
        val root = root("a")
        val session = session()
        session.load(root)
        pid("child.pid")

        session.fileSaved(root.resolve("Cargo.toml"))
        session.cancel(root)

        assertEquals(CargoLoad.NotLoaded, session.state(root))
    }

    @Test
    fun `closing during a load logs nothing at error level`() {
        script(SLEEPING_CHILD)
        val root = root("a")
        val session = session()
        LogCapture("dev.sluide.backgroundtasks.NamedThreads").use { log ->
            session.load(root)
            pid("child.pid")

            session.close()
            // A task on the closed executor's thread has ended once its thread is gone.
            await("the session's thread to end") { Thread.getAllStackTraces().keys.none { it.name == "Cargo" } }

            assertEquals(emptyList(), log.lines.filter { it.first == Level.SEVERE })
        }
    }

    @Test
    fun `closing while cargo is being found logs nothing at error level`() {
        script("exit 1")
        val asked = CountDownLatch(1)
        val session =
            CargoSession(
                {
                    asked.countDown()
                    // Blocks until close() interrupts the thread, which then ends the work.
                    Thread.sleep(60_000)
                    null
                },
                {},
                { true },
                { project },
                { _, _ -> true },
                60.seconds,
            ).also { sessions += it }
        LogCapture("dev.sluide.backgroundtasks.NamedThreads").use { log ->
            session.load(root("a"))
            assertTrue(asked.await(30, TimeUnit.SECONDS))

            session.close()
            await("the session's thread to end") { Thread.getAllStackTraces().keys.none { it.name == "Cargo" } }

            assertEquals(emptyList(), log.lines.filter { it.first == Level.SEVERE })
        }
    }

    @Test
    fun `close resets a root whose load was still queued`() {
        script(SLEEPING_CHILD)
        val a = root("a")
        val b = root("b")
        val session = session()
        session.load(a)
        pid("child.pid")
        session.load(b)
        assertEquals(CargoLoad.Loading, session.state(b))

        session.close()

        assertEquals(CargoLoad.NotLoaded, session.state(b))
        assertEquals(CargoLoad.NotLoaded, session.state(a))
    }

    @Test
    fun `close during a reload brings back the loaded state`() {
        script("if [ -f \"\$N/again\" ]; then $SLEEPING_CHILD; fi\ncat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = loadedRoot(session)
        val before = session.state(root)
        note("again").writeText("")
        session.load(root)
        pid("child.pid")

        session.close()
        await("the session's thread to end") { Thread.getAllStackTraces().keys.none { it.name == "Cargo" } }

        assertEquals(before, session.state(root))
    }

    @Test
    fun `cargo is asked not to link its output either`() {
        script("echo \"\$CARGO_TERM_HYPERLINKS\" > \"\$N/links\"\ncat \"\$FIXTURES/ws.json\"")
        val session = session()
        val root = root("a")

        session.load(root)

        awaitLoaded(session, root)
        assertEquals("false", note("links").readText().trim())
    }
}
