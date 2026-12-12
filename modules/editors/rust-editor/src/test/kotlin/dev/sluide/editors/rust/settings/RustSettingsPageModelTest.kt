package dev.sluide.editors.rust.settings

import dev.sluide.editors.rust.RustCheckCommand
import dev.sluide.editors.rust.RustSettings
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.settings.SettingsStore
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the Rust page adds to the shared server-tool page: the cargo path and the check command. */
class RustSettingsPageModelTest {
    @TempDir
    lateinit var dir: Path

    private val store by lazy { SettingsStore(dir.resolve("settings.properties")) }
    private val settings by lazy { RustSettings(store) }
    private val cargo by lazy { CargoSettings(store) }
    private val chosen = mutableListOf<String>()
    private var picked: Path? = null
    private val model by lazy {
        RustSettingsPageModel(settings, cargo) {
            chosen += it
            picked
        }
    }

    private fun executable(name: String): Path {
        val file = dir.resolve(name)
        file.writeText("#!/bin/sh\n")
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"))
        return file
    }

    @Test
    fun `loading shows the stored cargo path, empty for none, and the stored check command`() {
        val fresh = model
        fresh.load()
        assertEquals("", fresh.cargoPath.get())
        assertEquals(RustCheckCommand.CHECK, fresh.checkCommand.get())

        cargo.apply("/opt/cargo/bin/cargo")
        settings.applyCheckCommand(RustCheckCommand.CLIPPY)
        fresh.load()

        assertEquals("/opt/cargo/bin/cargo", fresh.cargoPath.get())
        assertEquals(RustCheckCommand.CLIPPY, fresh.checkCommand.get())
    }

    @Test
    fun `loading drops an unapplied edit`() {
        model.load()
        model.cargoPath.set("/edited")
        model.checkCommand.set(RustCheckCommand.OFF)

        model.load()

        assertEquals("", model.cargoPath.get())
        assertEquals(RustCheckCommand.CHECK, model.checkCommand.get())
    }

    @Test
    fun `an edit is stored only on apply`() {
        model.load()

        model.cargoPath.set("  /opt/cargo/bin/cargo ")
        model.checkCommand.set(RustCheckCommand.CLIPPY)
        assertNull(cargo.path)
        assertEquals(RustCheckCommand.CHECK, settings.checkCommand)

        model.apply()

        assertEquals("/opt/cargo/bin/cargo", cargo.path)
        assertEquals("/opt/cargo/bin/cargo", store.load()["rust.cargo.path"])
        assertEquals(RustCheckCommand.CLIPPY, settings.checkCommand)
        assertEquals("clippy", store.load()["rust.check.command"])
    }

    @Test
    fun `an empty cargo path on apply chooses none again`() {
        cargo.apply("/opt/cargo/bin/cargo")
        model.load()

        model.cargoPath.set("")
        model.apply()

        assertNull(cargo.path)
    }

    @Test
    fun `a cargo path that is no file is kept as typed, and the hint says it is ignored`() {
        model.load()

        model.cargoPath.set("relative/cargo")
        model.apply()

        assertEquals("relative/cargo", cargo.path)
        assertEquals(
            "Not an absolute path; Thoreau ignores it and looks for cargo itself.",
            model.cargoHint(),
        )
        // A folder passes isExecutable, but is no cargo.
        model.cargoPath.set(dir.toString())
        assertEquals(
            "Not an executable file; Thoreau ignores it and looks for cargo itself.",
            model.cargoHint(),
        )
        model.cargoPath.set(dir.resolve("missing").toString())
        assertEquals(
            "Not an executable file; Thoreau ignores it and looks for cargo itself.",
            model.cargoHint(),
        )
    }

    @Test
    fun `the hint is the standing one for an empty or usable cargo path`() {
        model.load()
        assertEquals(RustSettingsPageModel.CARGO_HINT, model.cargoHint())

        model.cargoPath.set(executable("cargo").toString())
        assertEquals(RustSettingsPageModel.CARGO_HINT, model.cargoHint())
    }

    @Test
    fun `the standing texts are the ones of the page`() {
        assertEquals(
            "Empty: Thoreau looks in the login shell's PATH, ~/.cargo/bin and Homebrew.",
            RustSettingsPageModel.CARGO_HINT,
        )
        assertEquals("Runs on load and on every save, in target/rust-analyzer.", RustSettingsPageModel.CHECK_HINT)
        assertEquals(
            listOf("cargo check", "cargo clippy", "Off"),
            RustCheckCommand.entries.map(RustSettingsPageModel::label),
        )
    }

    @Test
    fun `Browse offers the typed path and chooses the picked one, and keeps the typed one when cancelled`() {
        model.load()
        model.cargoPath.set("/old/cargo")

        picked = Path.of("/new/cargo")
        model.browse()
        assertEquals(listOf("/old/cargo"), chosen)
        assertEquals("/new/cargo", model.cargoPath.get())

        picked = null
        model.browse()
        assertEquals("/new/cargo", model.cargoPath.get())
    }

    @Test
    fun `a cleared draft chooses no cargo and shows the standing hint`() {
        cargo.apply("/opt/cargo/bin/cargo")
        model.load()

        model.cargoPath.set(null)

        assertEquals(RustSettingsPageModel.CARGO_HINT, model.cargoHint())
        model.apply()
        assertNull(cargo.path)
    }

    @Test
    fun `Browse starts from nothing when the draft is cleared`() {
        model.cargoPath.set(null)

        model.browse()

        assertEquals(listOf(""), chosen)
    }

    @Test
    fun `blanks around a usable path do not hide it, and a blank path is none`() {
        model.cargoPath.set("  ${executable("cargo")}  ")
        assertEquals(RustSettingsPageModel.CARGO_HINT, model.cargoHint())

        model.cargoPath.set("   ")
        assertEquals(RustSettingsPageModel.CARGO_HINT, model.cargoHint())
    }

    @Test
    fun `a path the file system cannot name is not absolute`() {
        // A NUL character is refused by Path.of on Linux and macOS.
        model.cargoPath.set("/opt/car\u0000go")

        assertEquals(
            "Not an absolute path; Thoreau ignores it and looks for cargo itself.",
            model.cargoHint(),
        )
    }
}
