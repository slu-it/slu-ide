package dev.sluide.editors.rust

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import dev.sluide.languageservers.SessionAccess
import dev.sluide.languageservers.SessionExtension
import dev.sluide.rustcommon.CargoSettings
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

/** rust-analyzer's own notification of its state (an LSP extension, sent once the client declares it). */
internal const val SERVER_STATUS = "experimental/serverStatus"

/** How rust-analyzer says it is: [OK], or a [WARNING] or [ERROR] with a message (no cargo, a failed load). */
internal enum class RustHealth {
    OK,
    WARNING,
    ERROR,
}

/**
 * One `experimental/serverStatus` of rust-analyzer: its [health], whether it is [quiescent] (loaded, nothing pending;
 * `false` again on every reload) and its [message], if any.
 */
internal data class RustStatus(
    val health: RustHealth,
    val quiescent: Boolean,
    val message: String?,
) {
    companion object {
        /**
         * The status [params] carries: `health` one of `ok`, `warning`, `error`, `quiescent` a boolean, `message` a
         * string or absent; null for params that are not one.
         */
        fun parse(params: JsonElement?): RustStatus? {
            val fields = params as? JsonObject ?: return null
            val health = HEALTHS[fields.string("health")] ?: return null
            val quiescent = (fields.get("quiescent") as? JsonPrimitive)?.takeIf { it.isBoolean } ?: return null
            val message = fields.get("message")
            if (message != null && !message.isJsonNull && fields.string("message") == null) return null
            return RustStatus(health, quiescent.asBoolean, fields.string("message"))
        }

        private val HEALTHS = mapOf("ok" to RustHealth.OK, "warning" to RustHealth.WARNING, "error" to RustHealth.ERROR)

        private fun JsonObject.string(name: String): String? =
            (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.asString
    }
}

/**
 * The Rust part of one window's rust-analyzer session: the server's latest status for the status line, the check
 * command sent as a configuration change, and a restart when the cargo path changes.
 */
internal class RustSession(
    private val access: SessionAccess,
    settings: RustSettings,
    cargoSettings: CargoSettings,
    private val dispatch: (Runnable) -> Unit,
    private val onClose: (RustSession) -> Unit,
) : SessionExtension {
    override val notifications: Set<String> = setOf(SERVER_STATUS)

    /** The server's latest status since its first folder; null before that and while no server runs. FX thread. */
    var status: RustStatus? = null
        private set

    /**
     * Whether the current server has not been sent a folder yet: its statuses are then those of the empty start
     * (roots-only-status.jsonl L4, L15: "Failed to discover workspace"), not of a project, and are dropped.
     */
    private var beforeFirstFolder = true

    private val closed = AtomicBoolean()

    // The settings call their listeners on the thread that applied (under the settings' lock): hand off.
    private val subscriptions =
        listOf(
            settings.onCheckCommandChange { command ->
                later { access.configurationChanged(rustAnalyzerOptions(command)) }
            },
            cargoSettings.onChange { later { access.restart() } },
        )

    /** Runs [action] on the FX thread unless the session closed meanwhile. */
    private fun later(action: () -> Unit) = dispatch(Runnable { if (!closed.get()) action() })

    /** A status of the current server, taken as sent once its first folder was added. */
    override fun onNotification(
        method: String,
        params: JsonElement?,
    ) {
        if (beforeFirstFolder) return
        status = RustStatus.parse(params) ?: return
        access.workspaceChanged()
    }

    override fun onFolderAdded(folder: Path) {
        beforeFirstFolder = false
    }

    override fun onConnected() {
        beforeFirstFolder = true
        forgetStatus()
    }

    override fun onStopped() = forgetStatus()

    private fun forgetStatus() {
        status = null
        access.workspaceChanged()
    }

    /** Starts the server again (the notice's Retry). FX thread. */
    fun restart() = access.restart()

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        subscriptions.forEach { it.close() }
        onClose(this)
    }
}
