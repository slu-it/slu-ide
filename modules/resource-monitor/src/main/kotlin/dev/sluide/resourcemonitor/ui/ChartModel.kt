package dev.sluide.resourcemonitor.ui

import dev.sluide.resourcemonitor.sampling.JvmSample
import dev.sluide.resourcemonitor.sampling.downsample
import java.time.Instant
import kotlin.math.ceil
import kotlin.math.max
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration

/** The spans the charts show, from now back. */
internal enum class Span(
    val label: String,
    val duration: Duration,
) {
    TEN_MINUTES("10 m", 10.minutes),
    THIRTY_MINUTES("30 m", 30.minutes),
    ONE_HOUR("1 h", 1.hours),
    THREE_HOURS("3 h", 3.hours),
}

/** One line of a chart: its legend [name] and its points in time order. */
internal data class Series(
    val name: String,
    val points: List<Pair<Instant, Double>>,
    /** Drawn dashed, as a limit rather than a measurement. */
    val dashed: Boolean = false,
)

/** One chart's lines; its y axis starts at 0 and ends at [yUpper], or fits the values when that is `null`. */
internal data class ChartData(
    val series: List<Series>,
    val yUpper: Double?,
)

/** The time axis all charts share: from [from] to [to]. */
internal data class TimeRange(
    val from: Instant,
    val to: Instant,
)

/** What the four charts show for a span. */
internal data class Charts(
    val time: TimeRange,
    val cpu: ChartData,
    val memory: ChartData,
    val threads: ChartData,
    val gc: ChartData,
)

/**
 * The charts over the [span] up to [now], from the whole recorded history [samples] (oldest first): the lines show the
 * samples newer than the span's start, each downsampled to at most [maxPoints], and the time axis starts at the span's
 * start or at the first sample, whichever is later.
 */
internal fun chartsOf(
    samples: List<JvmSample>,
    span: Duration,
    now: Instant,
    maxPoints: Int = 600,
): Charts {
    val spanStart = now.minus(span.toJavaDuration())
    val shown = samples.filter { it.time.isAfter(spanStart) }

    fun series(
        name: String,
        dashed: Boolean = false,
        value: (JvmSample) -> Double?,
    ) = Series(name, downsample(shown, maxPoints, value), dashed)

    fun mib(bytes: Long?): Double? = bytes?.let { it / BYTES_PER_MIB }

    val gc = series("GC time") { it.gcPercent }
    val largestGc = gc.points.maxOfOrNull { it.second } ?: 0.0
    return Charts(
        time = timeRange(samples.firstOrNull()?.time, spanStart, now),
        cpu =
            ChartData(
                listOf(
                    series("Thoreau") { it.processCpu },
                    series("Child processes") { it.childrenCpu },
                    series("Machine") { it.machineCpu },
                ),
                yUpper = 100.0,
            ),
        memory =
            ChartData(
                listOf(
                    series("Heap used") { mib(it.heapUsed) },
                    series("Heap committed") { mib(it.heapCommitted) },
                    series("Heap max", dashed = true) { mib(it.heapMax) },
                    series("Non-heap used") { mib(it.nonHeapUsed) },
                    series("Resident") { mib(it.rss) },
                ),
                yUpper = null,
            ),
        threads = ChartData(listOf(series("Live threads") { it.threads.toDouble() }), yUpper = null),
        gc = ChartData(listOf(gc), yUpper = max(GC_MIN_UPPER, ceil(largestGc / GC_MIN_UPPER) * GC_MIN_UPPER)),
    )
}

/**
 * From the span's start, or from the first sample when that is later, to [now]; at least [MIN_RANGE] long, so that the
 * `HH:mm` tick labels of a young history do not repeat (and an axis never has equal ends, which leave no ticks).
 */
private fun timeRange(
    first: Instant?,
    spanStart: Instant,
    now: Instant,
): TimeRange {
    val start = if (first != null && first.isAfter(spanStart)) first else spanStart
    val latestStart = now.minus(MIN_RANGE.toJavaDuration())
    val from = if (start.isAfter(latestStart)) latestStart else start
    return TimeRange(from, now)
}

private const val GC_MIN_UPPER = 5.0
private val MIN_RANGE = 5.minutes
