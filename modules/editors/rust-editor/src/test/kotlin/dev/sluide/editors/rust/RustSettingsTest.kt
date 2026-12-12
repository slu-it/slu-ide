package dev.sluide.editors.rust

import dev.sluide.settings.SettingsStore
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The rust-analyzer path's key and the check command; how a path is stored and read is tested in server-tools
 * (`ServerPathSettingTest`).
 */
class RustSettingsTest {
    @TempDir
    lateinit var dir: Path

    private val store by lazy { SettingsStore(dir.resolve("settings.properties")) }

    @Test
    fun `the rust-analyzer path is stored as rust analyzer path and read from there`() {
        RustSettings(store).apply("/opt/ra/rust-analyzer")

        assertEquals("/opt/ra/rust-analyzer", store.load()["rust.analyzer.path"])
        assertEquals("/opt/ra/rust-analyzer", RustSettings(store).path.get())
    }

    @Test
    fun `the check command is cargo check until another is applied`() {
        assertEquals(RustCheckCommand.CHECK, RustSettings(store).checkCommand)
        assertNull(store.load()["rust.check.command"])
    }

    @ParameterizedTest
    @CsvSource("CHECK,check", "CLIPPY,clippy", "OFF,off")
    fun `an applied check command is stored in lower case and read back by a new settings object`(
        command: RustCheckCommand,
        stored: String,
    ) {
        val settings = RustSettings(store)
        // Another value first, so that the default is not what the new object reads back.
        settings.applyCheckCommand(
            if (command ==
                RustCheckCommand.OFF
            ) {
                RustCheckCommand.CLIPPY
            } else {
                RustCheckCommand.OFF
            },
        )

        settings.applyCheckCommand(command)

        assertEquals(command, settings.checkCommand)
        assertEquals(stored, store.load()["rust.check.command"])
        assertEquals(command, RustSettings(store).checkCommand)
    }

    @ParameterizedTest
    @CsvSource("''", "bogus", "CLIPPY", "' clippy '")
    fun `an unknown stored value reads as cargo check`(stored: String) {
        store.update(mapOf("rust.check.command" to stored))

        assertEquals(RustCheckCommand.CHECK, RustSettings(store).checkCommand)
    }

    @Test
    fun `applying reports whether the command changed and tells the listeners only then`() {
        val settings = RustSettings(store)
        val seen = mutableListOf<RustCheckCommand>()
        settings.onCheckCommandChange { seen += it }

        assertFalse(settings.applyCheckCommand(RustCheckCommand.CHECK))
        assertTrue(settings.applyCheckCommand(RustCheckCommand.CLIPPY))
        assertFalse(settings.applyCheckCommand(RustCheckCommand.CLIPPY))
        assertTrue(settings.applyCheckCommand(RustCheckCommand.OFF))

        assertEquals(listOf(RustCheckCommand.CLIPPY, RustCheckCommand.OFF), seen)
    }

    @Test
    fun `a closed listener hears nothing more, and the others still do`() {
        val settings = RustSettings(store)
        val first = mutableListOf<RustCheckCommand>()
        val second = mutableListOf<RustCheckCommand>()
        val subscription = settings.onCheckCommandChange { first += it }
        settings.onCheckCommandChange { second += it }

        settings.applyCheckCommand(RustCheckCommand.CLIPPY)
        subscription.close()
        settings.applyCheckCommand(RustCheckCommand.OFF)

        assertEquals(listOf(RustCheckCommand.CLIPPY), first)
        assertEquals(listOf(RustCheckCommand.CLIPPY, RustCheckCommand.OFF), second)
    }

    @Test
    fun `a listener hears the command after it is stored`() {
        val settings = RustSettings(store)
        var stored: String? = null
        settings.onCheckCommandChange { stored = store.load()["rust.check.command"] }

        settings.applyCheckCommand(RustCheckCommand.OFF)

        assertEquals("off", stored)
    }

    @Test
    fun `a command that cannot be stored throws and leaves the command and the listeners alone`() {
        val settings = RustSettings(store)
        val seen = mutableListOf<RustCheckCommand>()
        settings.onCheckCommandChange { seen += it }
        // A folder where the settings file should be: the store cannot write it (as DockerSettingsTest does).
        dir.resolve("settings.properties").createDirectories()

        assertFailsWith<IOException> { settings.applyCheckCommand(RustCheckCommand.CLIPPY) }

        assertEquals(RustCheckCommand.CHECK, settings.checkCommand)
        assertEquals(emptyList(), seen)
    }
}
