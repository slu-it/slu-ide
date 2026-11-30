package dev.sluide.resourcemonitor.sampling

import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.toJavaDuration

/** The recorded samples of the last [retention], in memory only; thread-safe. */
internal class SampleHistory(
    retention: Duration = 3.hours,
) {
    private val retention = retention.toJavaDuration()
    private val samples = ArrayDeque<JvmSample>()

    /** Appends [sample] and drops the samples older than its time minus the retention. */
    fun add(sample: JvmSample) {
        val oldest = sample.time.minus(retention)
        synchronized(samples) {
            samples.addLast(sample)
            while (samples.first().time.isBefore(oldest)) samples.removeFirst()
        }
    }

    /** The samples newer than [now] minus [span], oldest first; all of them when the history is younger than [span]. */
    fun window(
        span: Duration,
        now: Instant,
    ): List<JvmSample> {
        val after = now.minus(span.toJavaDuration())
        return synchronized(samples) { samples.filter { it.time.isAfter(after) } }
    }
}
