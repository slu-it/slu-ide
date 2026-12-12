package dev.sluide.editors.rust

import com.google.gson.JsonNull
import com.google.gson.JsonParser
import dev.sluide.editors.rust.RustHealth.ERROR
import dev.sluide.editors.rust.RustHealth.OK
import dev.sluide.editors.rust.RustHealth.WARNING
import dev.sluide.rustcommon.CargoSettings
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class RustSessionTest {
    @TempDir
    lateinit var dir: Path

    private val fakes by lazy { RustFakes(dir) }
    private val cargoSettings by lazy { CargoSettings(fakes.store) }
    private val access = RecordingAccess()
    private val dispatch = QueuedDispatch()
    private val closed = mutableListOf<RustSession>()

    private val session by lazy { RustSession(access, fakes.settings, cargoSettings, dispatch) { closed += it } }

    /** The session once the first folder reached the server: its statuses count from then on. */
    private val loaded by lazy { session.also { it.onFolderAdded(dir) } }

    private val discoverMessage =
        "Failed to discover workspace.\nConsider adding the `Cargo.toml` of the workspace to the " +
            "[`linkedProjects`](https://rust-analyzer.github.io/book/configuration.html#linkedProjects) setting."

    @Test
    fun `the statuses of a load in folders mode and of a reload read as rust-analyzer sent them`() {
        // roots-only-status.jsonl: the empty start (L4, L15), the folder's load (L18, L35, L238), the reload after a
        // Cargo.toml change (L262, L400).
        assertEquals(
            listOf(
                RustStatus(WARNING, true, discoverMessage),
                RustStatus(ERROR, true, "$discoverMessage\n\nFailed to load workspaces."),
                RustStatus(ERROR, false, "Failed to load workspaces."),
                RustStatus(OK, false, null),
                RustStatus(OK, true, null),
                RustStatus(OK, false, null),
                RustStatus(OK, true, null),
            ),
            recordedStatuses("roots-only-status").map { RustStatus.parse(it) },
        )
    }

    @Test
    fun `the statuses without cargo read as an error that stays once the server is quiescent`() {
        // no-cargo-status.jsonl L5, L14, L27.
        assertEquals(
            listOf(
                RustStatus(OK, false, null),
                RustStatus(ERROR, false, "Failed to load workspaces."),
                RustStatus(ERROR, true, "Failed to load workspaces."),
            ),
            recordedStatuses("no-cargo-status").map { RustStatus.parse(it) },
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "null",
            "[]",
            "\"ok\"",
            "{}",
            """{"quiescent": true}""",
            """{"health": "ok"}""",
            """{"health": "fine", "quiescent": true}""",
            """{"health": 1, "quiescent": true}""",
            """{"health": "ok", "quiescent": "yes"}""",
            """{"health": "ok", "quiescent": true, "message": {"text": "x"}}""",
            """{"health": "ok", "quiescent": true, "message": 3}""",
            """{"health": "ok", "quiescent": [true]}""",
            """{"health": "ok", "quiescent": null}""",
            """{"health": ["ok"], "quiescent": true}""",
        ],
    )
    fun `params that are no status read as none`(params: String) {
        assertNull(RustStatus.parse(JsonParser.parseString(params)))
    }

    @Test
    fun `no params read as no status`() {
        assertNull(RustStatus.parse(null))
        assertNull(RustStatus.parse(JsonNull.INSTANCE))
    }

    @Test
    fun `it takes rust-analyzer's status notification`() {
        assertEquals(setOf("experimental/serverStatus"), session.notifications)
    }

    @Test
    fun `it keeps the latest status from the first folder on, through a load and a reload, asking the editors again`() {
        // roots-only-status.jsonl: the empty start's statuses (L4, L15) come before the folder is added (L16).
        val statuses = recordedStatuses("roots-only-status")
        val seen =
            statuses.mapIndexed { index, params ->
                if (index == 2) session.onFolderAdded(dir)
                session.onNotification(SERVER_STATUS, params)
                session.status
            }

        assertEquals(
            listOf(
                null,
                null,
                RustStatus(ERROR, false, "Failed to load workspaces."),
                RustStatus(OK, false, null),
                RustStatus(OK, true, null),
                RustStatus(OK, false, null),
                RustStatus(OK, true, null),
            ),
            seen,
        )
        assertEquals(statuses.size - 2, access.workspaceChanges.size)
    }

    @Test
    fun `a status is taken as sent, also one without the message its health had before`() {
        loaded.onNotification(SERVER_STATUS, status("error", false, "Failed to load workspaces."))
        loaded.onNotification(SERVER_STATUS, status("error", true, null))

        assertEquals(RustStatus(ERROR, true, null), loaded.status)
    }

    @Test
    fun `a notification that is no status changes nothing`() {
        loaded.onNotification(SERVER_STATUS, status("ok", true, null))
        loaded.onNotification(SERVER_STATUS, JsonParser.parseString("{}"))

        assertEquals(RustStatus(OK, true, null), loaded.status)
        assertEquals(1, access.workspaceChanges.size)
    }

    @Test
    fun `a stopped or a new server has no status until it sends one after its first folder`() {
        loaded.onNotification(SERVER_STATUS, status("error", true, "Failed to load workspaces."))
        loaded.onStopped()
        assertNull(loaded.status)
        assertEquals(2, access.workspaceChanges.size)

        loaded.onNotification(SERVER_STATUS, status("ok", true, null))
        loaded.onConnected()
        assertNull(loaded.status)
        assertEquals(4, access.workspaceChanges.size)

        // The new server's empty start, then its first folder.
        loaded.onNotification(SERVER_STATUS, status("warning", true, "Failed to discover workspace."))
        assertNull(loaded.status)
        assertEquals(4, access.workspaceChanges.size)
        loaded.onFolderAdded(dir)
        loaded.onNotification(SERVER_STATUS, status("ok", false, null))
        assertEquals(RustStatus(OK, false, null), loaded.status)
    }

    @Test
    fun `a changed check command reaches the server as a configuration change, handed to the FX thread`() {
        session.status

        fakes.settings.applyCheckCommand(RustCheckCommand.CLIPPY)
        assertEquals(emptyList(), access.configurations)

        dispatch.runAll()
        assertEquals(listOf<Any>(rustAnalyzerOptions(RustCheckCommand.CLIPPY)), access.configurations)
    }

    @Test
    fun `a changed cargo path restarts the server, handed to the FX thread`() {
        session.status

        cargoSettings.apply("/opt/cargo/bin/cargo")
        assertEquals(0, access.restarts.size)

        dispatch.runAll()
        assertEquals(1, access.restarts.size)
    }

    @Test
    fun `Retry restarts the server`() {
        session.restart()

        assertEquals(1, access.restarts.size)
    }

    @Test
    fun `closed, it follows no setting any more and is closed once`() {
        session.close()
        session.close()

        fakes.settings.applyCheckCommand(RustCheckCommand.OFF)
        cargoSettings.apply("/opt/cargo/bin/cargo")
        assertEquals(0, dispatch.size)
        assertEquals(1, closed.size)
        assertSame(session, closed.single())
    }

    @Test
    fun `a change handed over before the close is dropped`() {
        session.status
        fakes.settings.applyCheckCommand(RustCheckCommand.OFF)
        cargoSettings.apply("/opt/cargo/bin/cargo")

        session.close()
        dispatch.runAll()

        assertEquals(emptyList(), access.configurations)
        assertEquals(0, access.restarts.size)
    }
}
