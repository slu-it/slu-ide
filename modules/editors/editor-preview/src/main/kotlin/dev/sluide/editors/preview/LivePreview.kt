package dev.sluide.editors.preview

import dev.sluide.backgroundtasks.NamedThreads
import dev.sluide.projectdata.ProjectDataStore
import javafx.beans.property.BooleanProperty
import javafx.beans.property.SimpleBooleanProperty
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import tools.jackson.databind.node.ObjectNode
import java.time.Duration
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference

/**
 * Whether previews follow the editor's unsaved text (ADR 0209): one user-wide switch, on by default, like Soft Wrap
 * (ADR 0130), `{"live": false}` in the top-level field `preview` of `shared.json` (ADR 0101). A [PreviewFileView] binds
 * to [enabled] once a host's window has this service ([dev.sluide.editors.core.FileViewHost.windowService]); without
 * one it keeps a switch of its own, off. So toggling it in one preview changes all of them, in every window.
 *
 * Read once on first use of [enabled]. Setting it writes off the FX thread; changes within [writeDelay] of each other
 * end in one write of the latest value. When the app quits ([destroy]) a pending write is done at once, and so is every
 * later change. Only `false` is written: on removes the key, and a `preview` left empty goes too; other fields of
 * `preview` stay. A missing or invalid value, or a `preview` that is no JSON object, reads as on. FX thread.
 */
@Component
class LivePreview internal constructor(
    private val store: ProjectDataStore,
    private val writeDelay: Duration,
    private val writer: Executor,
) : DisposableBean {
    @Autowired
    constructor(
        store: ProjectDataStore,
    ) : this(store, Duration.ofMillis(300), NamedThreads.single("sluide-live-preview"))

    private val pending = AtomicReference<Boolean?>()

    /** Held while taking and writing the pending value, so that [destroy] waits for a write in progress. */
    private val writeLock = Any()

    @Volatile
    private var closed = false

    @Volatile
    private var warned = false

    /**
     * Whether previews follow the editor's text; FX thread only. Read from shared.json on first access; setting it
     * saves shortly after, off the FX thread.
     */
    val enabled: BooleanProperty by lazy(LazyThreadSafetyMode.NONE) {
        SimpleBooleanProperty(this, "enabled", read()).apply { addListener { _, _, on -> save(on) } }
    }

    /** The app quits: the writer is a daemon thread, so a pending value is written now; later saves write at once. */
    override fun destroy() {
        closed = true
        flush()
    }

    private fun save(on: Boolean) {
        if (closed) {
            pending.set(on)
            flush()
        } else if (pending.getAndSet(on) == null) {
            writer.execute {
                // Changes arriving meanwhile replace the pending value; this task writes the latest of them.
                try {
                    Thread.sleep(writeDelay)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
                flush()
            }
        }
    }

    private fun flush() {
        synchronized(writeLock) { pending.getAndSet(null)?.let(::write) }
    }

    private fun read(): Boolean {
        val preview = store.readShared()?.get(FIELD) as? ObjectNode ?: return true
        return preview.get(LIVE)?.takeIf { it.isBoolean }?.asBoolean() ?: true
    }

    private fun write(on: Boolean) {
        val written =
            store.updateShared { root ->
                val preview = root.get(FIELD) as? ObjectNode
                if (!on) {
                    root.set(FIELD, (preview ?: root.objectNode()).put(LIVE, false))
                } else if (preview != null) {
                    preview.remove(LIVE)
                    if (preview.isEmpty) root.remove(FIELD)
                }
            }
        if (!written && !warned) {
            warned = true
            System
                .getLogger(LivePreview::class.java.name)
                .log(System.Logger.Level.WARNING, "Live preview not saved: the shared data file cannot be written")
        }
    }

    private companion object {
        const val FIELD = "preview"
        const val LIVE = "live"
    }
}
