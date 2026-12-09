package dev.sluide.editors.asciidoc.engine

import javafx.application.Platform
import org.asciidoctor.Asciidoctor
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * The app's one Asciidoctor (ADR 0210): AsciidoctorJ on JRuby, created on the daemon thread `asciidoctor-start` by
 * the first [start], with the extensions of [Conversion] registered once. One instance converts on several threads at
 * once; each conversion collects its includes, lines and problems in its own thread-local [ConversionContext].
 *
 * [factory] creates the instance (tests: a failing or slow one), [dispatch] runs the [whenReady] callbacks on the FX
 * thread, and [onFxThread] tells the FX thread, where [convert] refuses to run. [awaitReady] asks its cancel check
 * every [pollMillis]; the start and [close] wake it at once.
 */
@Component
internal class AsciidocEngine internal constructor(
    private val factory: () -> Asciidoctor,
    private val dispatch: (Runnable) -> Unit,
    private val onFxThread: () -> Boolean,
    private val pollMillis: Long = POLL_MILLIS,
) : AsciidocConversions,
    AutoCloseable {
    @Autowired
    constructor() : this({ Asciidoctor.Factory.create() }, Platform::runLater, Platform::isFxApplicationThread)

    private val lock = Object()

    // All guarded by lock. The start sets instance or failure once; close drops the instance.
    private var started = false
    private var settled = false
    private var closed = false
    private var instance: Asciidoctor? = null
    private var failure: Throwable? = null
    private val callbacks = mutableListOf<() -> Unit>()

    override val ready: Boolean get() = synchronized(lock) { instance != null }

    override fun start() {
        synchronized(lock) {
            if (started || closed) return
            started = true
        }
        Thread(::initialize, "asciidoctor-start")
            .apply {
                isDaemon = true
                // JRuby finds its gems through the context class loader: in the fat jar, the one that loaded this class.
                contextClassLoader = AsciidocEngine::class.java.classLoader
            }.start()
    }

    private fun initialize() {
        var created: Asciidoctor? = null
        val error =
            try {
                created = factory()
                Conversion.register(created)
                null
            } catch (e: Throwable) {
                // A registration that failed leaves an instance without our extensions: it must not convert.
                created?.shutdown()
                created = null
                e
            }
        val waiting: List<() -> Unit>
        val discard: Asciidoctor?
        synchronized(lock) {
            settled = true
            failure = error
            discard = created.takeIf { closed }
            if (!closed) instance = created
            waiting = callbacks.toList()
            callbacks.clear()
            lock.notifyAll()
        }
        discard?.shutdown()
        dispatchAll(waiting)
    }

    /**
     * Hands each callback to [dispatch]; one that fails does not keep the others. `Platform.runLater` throws only once
     * the FX toolkit has exited, when no callback can run anyway, so the failure is dropped.
     */
    private fun dispatchAll(waiting: List<() -> Unit>) {
        for (callback in waiting) runCatching { dispatch(Runnable(callback)) }
    }

    override fun whenReady(callback: () -> Unit) {
        start()
        synchronized(lock) {
            if (closed) return
            if (!settled) {
                callbacks += callback
                return
            }
        }
        dispatch(Runnable(callback))
    }

    override fun awaitReady(cancelled: () -> Boolean): Boolean {
        check(!onFxThread()) { FX_THREAD }
        start()
        try {
            while (!cancelled()) {
                synchronized(lock) {
                    if (settled || closed) return instance != null
                    lock.wait(pollMillis)
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return false
    }

    override fun convert(
        text: String,
        file: Path,
        root: Path,
    ): AsciidocResult {
        check(!onFxThread()) { FX_THREAD }
        val asciidoctor =
            synchronized(lock) {
                check(!closed) { "The AsciiDoc engine is closed" }
                failure?.let { throw IllegalStateException("Asciidoctor failed to start", it) }
                instance ?: throw EngineNotReady()
            }
        return Conversion(asciidoctor, text, file, root).run()
    }

    /** Shuts Asciidoctor down; later conversions throw. Spring calls it when the context closes. */
    override fun close() {
        val running =
            synchronized(lock) {
                closed = true
                lock.notifyAll()
                instance.also { instance = null }
            }
        running?.shutdown()
    }

    private companion object {
        const val POLL_MILLIS = 100L
        const val FX_THREAD = "AsciiDoc is converted off the FX thread"
    }
}
