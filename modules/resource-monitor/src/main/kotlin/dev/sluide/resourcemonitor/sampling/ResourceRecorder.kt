package dev.sluide.resourcemonitor.sampling

import dev.sluide.backgroundtasks.NamedThreads
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val log = System.getLogger(ResourceRecorder::class.java.name)

/**
 * Takes a [JvmSample] every [interval] on its own thread into [history], from [start] to [stop], and tells the
 * listeners on that thread after each one.
 */
internal class ResourceRecorder(
    private val interval: Duration = 2.seconds,
    private val sample: () -> JvmSample = JvmSampler().let { sampler -> { sampler.sample(Instant.now()) } },
    private val executor: () -> ScheduledExecutorService = { NamedThreads.scheduled("sluide-resource-recorder") },
) {
    val history = SampleHistory()
    private val listeners = CopyOnWriteArrayList<(JvmSample) -> Unit>()
    private var running: ScheduledExecutorService? = null

    /**
     * Starts sampling, the first sample right away; does nothing while it runs. A start right after [stop], while the
     * old schedule still finishes its sample, is not supported (the app starts the recorder once).
     */
    @Synchronized
    fun start() {
        if (running != null) return
        running =
            executor().apply {
                scheduleAtFixedRate(::tick, 0, interval.inWholeMilliseconds, TimeUnit.MILLISECONDS)
            }
    }

    /** Stops sampling; a sample being taken is finished. Does nothing when stopped. */
    @Synchronized
    fun stop() {
        running?.shutdown()
        running = null
    }

    /** How many listeners are added and not closed. */
    internal val listenerCount: Int get() = listeners.size

    /** Calls [listener] on the recorder's thread after each sample until the returned handle is closed. */
    fun addListener(listener: (JvmSample) -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }

    private fun tick() {
        // A periodic task that throws is not run again, so nothing may escape.
        val taken =
            try {
                sample()
            } catch (e: Exception) {
                log.log(System.Logger.Level.WARNING, "A resource sample failed", e)
                return
            }
        history.add(taken)
        for (listener in listeners) {
            try {
                listener(taken)
            } catch (e: Exception) {
                log.log(System.Logger.Level.WARNING, "A resource sample listener failed", e)
            }
        }
    }
}
