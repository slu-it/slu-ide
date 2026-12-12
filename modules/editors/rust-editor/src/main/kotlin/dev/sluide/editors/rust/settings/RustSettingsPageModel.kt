package dev.sluide.editors.rust.settings

import dev.sluide.editors.rust.RustCheckCommand
import dev.sluide.editors.rust.RustSettings
import dev.sluide.rustcommon.CargoSettings
import javafx.beans.property.ObjectProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.property.SimpleStringProperty
import javafx.beans.property.StringProperty
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * The Rust page's parts beyond the shared server-tool page: the cargo path and the check command, drafts applied by
 * [apply] like the page's server path. [chooseCargo] lets the user pick a file, starting at the typed path; null when
 * cancelled. A cargo path that cannot be used is kept as typed ([CargoSettings] stores it; the lookup skips it), the
 * hint says so.
 */
internal class RustSettingsPageModel(
    private val settings: RustSettings,
    private val cargo: CargoSettings,
    private val chooseCargo: (current: String) -> Path?,
) {
    /** The draft cargo path; empty means Thoreau finds cargo. */
    val cargoPath: StringProperty = SimpleStringProperty("")

    /** The draft check command. */
    val checkCommand: ObjectProperty<RustCheckCommand> = SimpleObjectProperty(RustCheckCommand.CHECK)

    /** Shows the stored values, dropping unapplied edits. */
    fun load() {
        cargoPath.set(cargo.path.orEmpty())
        checkCommand.set(settings.checkCommand)
    }

    /** Stores both drafts. */
    fun apply() {
        cargo.apply(cargoPath.get().orEmpty())
        settings.applyCheckCommand(checkCommand.get())
    }

    /** Picks the cargo file and shows it as the draft. */
    fun browse() {
        val chosen = chooseCargo(cargoPath.get().orEmpty()) ?: return
        cargoPath.set(chosen.toString())
    }

    /** The hint below the cargo path: the standing one, or why the typed path is ignored. */
    fun cargoHint(): String {
        val typed = cargoPath.get()?.trim().orEmpty()
        if (typed.isEmpty()) return CARGO_HINT
        val file =
            try {
                Path.of(typed)
            } catch (_: InvalidPathException) {
                null
            }
        return when {
            file == null || !file.isAbsolute -> "Not an absolute path; $IGNORED"
            !Files.isExecutable(file) || Files.isDirectory(file) -> "Not an executable file; $IGNORED"
            else -> CARGO_HINT
        }
    }

    companion object {
        private const val IGNORED = "Thoreau ignores it and looks for cargo itself."
        const val CARGO_HINT = "Empty: Thoreau looks in the login shell's PATH, ~/.cargo/bin and Homebrew."
        const val CHECK_HINT = "Runs on load and on every save, in target/rust-analyzer."

        fun label(command: RustCheckCommand): String =
            when (command) {
                RustCheckCommand.CHECK -> "cargo check"
                RustCheckCommand.CLIPPY -> "cargo clippy"
                RustCheckCommand.OFF -> "Off"
            }
    }
}
