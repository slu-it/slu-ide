package dev.sluide.rustcommon

import dev.sluide.settings.SettingsStore
import org.springframework.stereotype.Component
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The cargo the user chose instead of the one Thoreau finds: an absolute path stored under [KEY] in the
 * [SettingsStore]; empty means Thoreau finds it ([CargoToolchains]). A path that is missing or not executable is kept as
 * typed; the lookup skips it. Any thread may read and change it.
 */
@Component
class CargoSettings(
    private val store: SettingsStore,
) {
    @Volatile private var current: String? =
        store
            .load()[KEY]
            .orEmpty()
            .trim()
            .ifEmpty { null }

    private val listeners = CopyOnWriteArrayList<(String?) -> Unit>()

    /** The chosen cargo as typed (trimmed), null when none is chosen. */
    val path: String?
        get() = current

    /**
     * Stores [cargoPath] (trimmed; empty chooses none) and then tells the listeners; nothing happens if it is the path
     * in use.
     *
     * @throws IOException if it cannot be stored; it is then not changed either.
     */
    @Throws(IOException::class)
    fun apply(cargoPath: String) {
        val trimmed = cargoPath.trim().ifEmpty { null }
        if (trimmed == current) return
        store.update(mapOf(KEY to trimmed.orEmpty()))
        current = trimmed
        listeners.forEach { it(trimmed) }
    }

    /** Calls [listener] with the new path after every change; closing the result removes it. */
    fun onChange(listener: (String?) -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    companion object {
        const val KEY = "rust.cargo.path"
    }
}
