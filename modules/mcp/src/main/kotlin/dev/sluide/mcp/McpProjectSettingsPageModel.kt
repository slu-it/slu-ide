package dev.sluide.mcp

import javafx.beans.property.ReadOnlyStringProperty
import javafx.beans.property.ReadOnlyStringWrapper
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleStringProperty
import java.io.IOException
import java.nio.file.Path

private val INVALID_PORT = "The port must be a number from ${USER_PORTS.first} to ${USER_PORTS.last}."

/**
 * The Thoreau MCP page of Project Settings (ADR 0220): the draft switch and port. [changed] is told after changed
 * settings were stored. An empty port means "picked automatically". FX thread; [apply] blocks on the project's data.
 */
internal class McpProjectSettingsPageModel(
    private val settings: McpProjectSettings,
    private val changed: (Path) -> Unit,
) {
    val enabled = SimpleBooleanProperty(true)
    val port = SimpleStringProperty("")

    private val errorWrapper = ReadOnlyStringWrapper("")

    /** Why [port] cannot be applied; empty when it can. */
    val error: ReadOnlyStringProperty = errorWrapper.readOnlyProperty

    /** What the page's fields held when loaded or last applied. */
    private var shown = McpSettings()

    init {
        port.subscribe { text -> errorWrapper.set(if (isValid(text)) "" else INVALID_PORT) }
    }

    fun load(folder: Path) {
        shown = settings.read(folder)
        enabled.set(shown.enabled)
        port.set(shown.port?.toString().orEmpty())
    }

    /**
     * Stores the draft for the project in [folder], if the user changed it: an OK for another page writes no data file
     * and cuts no session off. A port the user did not change stays as stored, which a session may have picked since
     * the page was loaded.
     *
     * @throws IOException when the port is invalid (nothing is stored) or the settings cannot be saved.
     */
    @Throws(IOException::class)
    fun apply(folder: Path) {
        val text = port.get()
        if (!isValid(text)) throw IOException(INVALID_PORT)
        val draft = McpSettings(portOf(text), enabled.get())
        if (draft == shown) return
        val port = if (draft.port == shown.port) settings.read(folder).port else draft.port
        if (!settings.write(folder, draft.copy(port = port))) {
            throw IOException("Cannot store the Thoreau MCP settings of the project.")
        }
        shown = draft
        changed(folder)
    }

    private fun portOf(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in USER_PORTS }

    private fun isValid(text: String) = text.isBlank() || portOf(text) != null
}
