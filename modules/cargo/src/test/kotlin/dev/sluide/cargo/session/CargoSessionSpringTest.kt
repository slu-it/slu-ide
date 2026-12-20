package dev.sluide.cargo.session

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.projecttrust.ProjectTrust
import dev.sluide.projecttrust.ProjectTrustCheck
import dev.sluide.projecttrust.TrustFinding
import dev.sluide.projecttrust.TrustedProjects
import dev.sluide.rustcommon.CARGO_TRUST_CHECK_ID
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.rustcommon.CargoToolchains
import dev.sluide.rustcommon.CargoTrustCheck
import dev.sluide.rustcommon.toolchainsWithoutCargo
import dev.sluide.settings.SettingsStore
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The session as Spring builds it, over the real `ProjectTrust`, `CargoTrustCheck` and `CargoCoverage`. What needs a
 * cargo (the login shell looks for it) is not reached: `find`, `forget` and the 60 s limit stay untested here.
 */
class CargoSessionSpringTest {
    @TempDir
    lateinit var dir: Path

    private val closeables = mutableListOf<AutoCloseable>()

    private val project by lazy { dir.resolve("project").createDirectories() }

    @AfterEach
    fun close() = closeables.forEach { it.close() }

    private fun session(): Pair<CargoSession, ProjectTrust> {
        val store = SettingsStore(dir.resolve("settings/settings.properties"))
        val projects =
            ProjectDataStore(dir.resolve("settings/projects"), dir.resolve("settings/outside.json"), emptyList())
        val trust =
            ProjectTrust(
                listOf(CargoTrustCheck()),
                TrustedProjects(projects),
                BackgroundTasks.forTests(),
                Runnable::run,
            )
        closeables += trust
        val session = CargoSession(trust, CargoToolchains(CargoSettings(store)))
        closeables += session
        // The check finds the Cargo root, so the folder asks and the tool stays off.
        project
            .resolve("a")
            .createDirectories()
            .resolve("Cargo.toml")
            .writeText("")
        trust.open(project)
        assertFalse(trust.awaitAllows(CARGO_TRUST_CHECK_ID))
        return session to trust
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 30_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out" }
            Thread.sleep(10)
        }
    }

    @Test
    fun `a root inside the opened folder of an untrusted project is Untrusted`() {
        val (session, _) = session()
        val root = project.resolve("a")

        session.load(root)

        await { session.state(root) == CargoLoad.Untrusted }
    }

    @Test
    fun `a root outside the opened folder is outside the coverage`() {
        val (session, _) = session()
        val outside = dir.resolve("elsewhere").createDirectories()

        session.load(outside)

        await { session.state(outside) == CargoLoad.OutsideCoverage }
        assertEquals(CargoLoad.NotLoaded, session.state(project.resolve("a")))
    }

    /** A trust check named `cargo` that counts its runs and finds [finding] each time (none: cargo may run). */
    private class CountingCheck(
        private val finding: Boolean,
    ) : ProjectTrustCheck {
        override val id = CARGO_TRUST_CHECK_ID
        override val name = "Cargo"
        val runs = AtomicInteger()

        override fun check(folder: Path): List<TrustFinding> {
            runs.incrementAndGet()
            return if (finding) listOf(TrustFinding("Cargo builds in a")) else emptyList()
        }
    }

    private fun built(check: CountingCheck): Triple<CargoSession, CargoToolchains, ProjectTrust> {
        val store = SettingsStore(dir.resolve("settings/settings.properties"))
        val projects =
            ProjectDataStore(dir.resolve("settings/projects"), dir.resolve("settings/outside.json"), emptyList())
        val trust = ProjectTrust(listOf(check), TrustedProjects(projects), BackgroundTasks.forTests(), Runnable::run)
        closeables += trust
        val toolchains = toolchainsWithoutCargo(CargoSettings(store), dir.resolve("home"))
        // The constructor Spring uses: the trust and the toolchains are all it takes.
        val session = CargoSession(trust, toolchains)
        closeables += session
        project
            .resolve("a")
            .createDirectories()
            .resolve("Cargo.toml")
            .writeText("")
        trust.open(project)
        trust.awaitAllows(CARGO_TRUST_CHECK_ID)
        return Triple(session, toolchains, trust)
    }

    @Test
    fun `the load after a saved Cargo file runs the trust check again, through the real trust`() {
        val check = CountingCheck(finding = true)
        val (session, _, _) = built(check)
        val root = project.resolve("a")
        session.load(root)
        await { session.state(root) == CargoLoad.Untrusted }
        assertEquals(1, check.runs.get(), "the first load asks the settled answer")

        session.fileSaved(root.resolve("Cargo.toml"))
        session.load(root)

        await { check.runs.get() == 2 }
        await { session.state(root) == CargoLoad.Untrusted }
    }

    @Test
    fun `the recheck of the real trust lets the load go on when the folder was trusted`() {
        val check = CountingCheck(finding = true)
        val (session, _, trust) = built(check)
        val root = project.resolve("a")
        session.load(root)
        await { session.state(root) == CargoLoad.Untrusted }
        assertTrue(trust.decide(trust.state.get(), trusted = true, remember = false))
        session.fileSaved(root.resolve("Cargo.toml"))

        session.load(root)

        // The recheck found what the user trusted, so the load went on to look for cargo, which this machine lacks.
        await { check.runs.get() == 2 && session.state(root) == CargoLoad.NoToolchain }
    }

    @Test
    fun `a forget of the real toolchains resets a root that found no cargo`() {
        val (session, toolchains, _) = built(CountingCheck(finding = false))
        val root = project.resolve("a")
        session.load(root)
        await { session.state(root) == CargoLoad.NoToolchain }

        toolchains.forget()

        assertEquals(CargoLoad.NotLoaded, session.state(root))
    }

    @Test
    fun `trusting the folder through the real trust resets a root that was found untrusted`() {
        val (session, _, trust) = built(CountingCheck(finding = true))
        val root = project.resolve("a")
        session.load(root)
        await { session.state(root) == CargoLoad.Untrusted }

        assertTrue(trust.decide(trust.state.get(), trusted = true, remember = false))

        assertEquals(CargoLoad.NotLoaded, session.state(root))
    }

    @Test
    fun `a closed session no longer follows the real trust`() {
        val (session, _, trust) = built(CountingCheck(finding = true))
        val root = project.resolve("a")
        session.load(root)
        await { session.state(root) == CargoLoad.Untrusted }
        session.close()

        assertTrue(trust.decide(trust.state.get(), trusted = true, remember = false))

        assertEquals(CargoLoad.Untrusted, session.state(root))
    }
}
