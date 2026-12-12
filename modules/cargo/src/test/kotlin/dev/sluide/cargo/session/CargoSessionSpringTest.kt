package dev.sluide.cargo.session

import dev.sluide.backgroundtasks.BackgroundTasks
import dev.sluide.projectdata.ProjectDataStore
import dev.sluide.projecttrust.ProjectTrust
import dev.sluide.projecttrust.TrustedProjects
import dev.sluide.rustcommon.CARGO_TRUST_CHECK_ID
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.rustcommon.CargoToolchains
import dev.sluide.rustcommon.CargoTrustCheck
import dev.sluide.settings.SettingsStore
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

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
}
