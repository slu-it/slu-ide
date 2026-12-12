package dev.sluide.editors.rust

import dev.sluide.servertools.ServerPathSetting
import dev.sluide.settings.SettingsStore
import org.springframework.stereotype.Component
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

private const val ANALYZER_PATH_KEY = "rust.analyzer.path"
private const val CHECK_COMMAND_KEY = "rust.check.command"

/**
 * What rust-analyzer runs on load and on every save (`cargo check`, `cargo clippy` or nothing),
 * and how it is stored.
 */
enum class RustCheckCommand(
    internal val stored: String,
) {
    CHECK("check"),
    CLIPPY("clippy"),
    OFF("off"),
    ;

    internal companion object {
        /** The command stored as [text]; anything else, also none, is [CHECK]. */
        fun parse(text: String?): RustCheckCommand = entries.firstOrNull { it.stored == text } ?: CHECK
    }
}

/**
 * The Rust settings: the rust-analyzer executable the user chose (`rust.analyzer.path`, an absolute path; empty:
 * Thoreau's download), see [ServerPathSetting], and the check command rust-analyzer runs (`rust.check.command`:
 * `check`, `clippy` or `off`; unknown values read as `check`). Any thread may read and change the command; changes
 * are serialized, and the listeners run on the thread that applied (the FX thread from the settings page) while the
 * lock is held, so a listener hands its work off and does not block.
 */
@Component
class RustSettings(
    private val store: SettingsStore,
) : ServerPathSetting(store, ANALYZER_PATH_KEY) {
    @Volatile private var command = RustCheckCommand.parse(store.load()[CHECK_COMMAND_KEY])

    private val listeners = CopyOnWriteArrayList<(RustCheckCommand) -> Unit>()

    /** The check command in use. */
    val checkCommand: RustCheckCommand get() = command

    /**
     * Stores [value] and then tells the listeners; true if it changed, nothing happens (false) if it is the command in
     * use.
     *
     * @throws IOException if it cannot be stored; it is then not changed either.
     */
    @Synchronized
    @Throws(IOException::class)
    fun applyCheckCommand(value: RustCheckCommand): Boolean {
        if (value == command) return false
        store.update(mapOf(CHECK_COMMAND_KEY to value.stored))
        command = value
        listeners.forEach { it(value) }
        return true
    }

    /** Calls [listener] with the new command after every change; closing the result removes it. */
    fun onCheckCommandChange(listener: (RustCheckCommand) -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }
}
