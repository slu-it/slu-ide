package dev.sluide.resourcemonitor.ui

import dev.sluide.resourcemonitor.sampling.JvmSample
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private val NOW: Instant = Instant.parse("2026-11-30T12:00:00Z")
private const val MIB = 1024L * 1024

private fun ago(duration: Duration): Instant = NOW.minus(duration.toJavaDuration())

private fun sample(
    time: Instant,
    processCpu: Double? = 1.0,
    childrenCpu: Double? = 2.0,
    machineCpu: Double? = 3.0,
    heapUsed: Long = 10 * MIB,
    heapCommitted: Long = 20 * MIB,
    heapMax: Long? = 40 * MIB,
    nonHeapUsed: Long = 5 * MIB,
    rss: Long? = 60 * MIB,
    threads: Int = 30,
    gcPercent: Double? = 0.5,
) = JvmSample(
    time = time,
    processCpu = processCpu,
    childrenCpu = childrenCpu,
    machineCpu = machineCpu,
    heapUsed = heapUsed,
    heapCommitted = heapCommitted,
    heapMax = heapMax,
    nonHeapUsed = nonHeapUsed,
    rss = rss,
    threads = threads,
    gcPercent = gcPercent,
)

private fun Series.values() = points.map { it.second }

class ChartModelTest {
    @Test
    fun `the time axis starts at the first sample when the history is younger than the span`() {
        val charts = chartsOf(listOf(sample(ago(7.minutes)), sample(ago(30.seconds)), sample(NOW)), 10.minutes, NOW)

        assertEquals(TimeRange(ago(7.minutes), NOW), charts.time)
    }

    @Test
    fun `a history older than the span shows from the span's start, without the older samples`() {
        val samples = listOf(sample(ago(50.minutes)), sample(ago(30.minutes)), sample(ago(5.minutes)))

        val charts = chartsOf(samples, 30.minutes, NOW)

        assertEquals(TimeRange(ago(30.minutes), NOW), charts.time)
        assertEquals(
            listOf(ago(5.minutes)),
            charts.cpu.series[0]
                .points
                .map { it.first },
        )
    }

    @Test
    fun `without samples the time axis covers the span`() {
        assertEquals(TimeRange(ago(10.minutes), NOW), chartsOf(emptyList(), 10.minutes, NOW).time)
    }

    @Test
    fun `the time axis covers at least 5 minutes, so that its HH_mm labels do not repeat`() {
        val young = chartsOf(listOf(sample(ago(4.minutes)), sample(NOW)), 10.minutes, NOW)
        val fresh = chartsOf(listOf(sample(NOW)), 10.minutes, NOW)

        assertEquals(TimeRange(ago(5.minutes), NOW), young.time)
        assertEquals(TimeRange(ago(5.minutes), NOW), fresh.time)
    }

    @Test
    fun `the CPU chart shows Thoreau, the child processes and the machine from 0 to 100, without unknown values`() {
        val samples =
            listOf(
                sample(ago(4.seconds), processCpu = null, childrenCpu = null, machineCpu = 30.0),
                sample(ago(2.seconds), processCpu = 12.0, childrenCpu = 4.5, machineCpu = null),
            )

        val cpu = chartsOf(samples, 10.minutes, NOW).cpu

        assertEquals(100.0, cpu.yUpper)
        assertEquals(listOf("Thoreau", "Child processes", "Machine"), cpu.series.map { it.name })
        assertEquals(listOf(ago(2.seconds) to 12.0), cpu.series[0].points)
        assertEquals(listOf(ago(2.seconds) to 4.5), cpu.series[1].points)
        assertEquals(listOf(ago(4.seconds) to 30.0), cpu.series[2].points)
    }

    @Test
    fun `the memory chart shows the heap, non-heap and resident memory in MiB, the heap max dashed`() {
        val samples =
            listOf(
                sample(ago(4.seconds), heapMax = null, rss = null),
                sample(
                    ago(2.seconds),
                    heapUsed = 3 * MIB / 2,
                    heapCommitted = 2 * MIB,
                    heapMax = 8 * MIB,
                    nonHeapUsed = MIB / 4,
                    rss = 100 * MIB,
                ),
            )

        val memory = chartsOf(samples, 10.minutes, NOW).memory

        assertEquals(null, memory.yUpper)
        assertEquals(
            listOf("Heap used", "Heap committed", "Heap max", "Non-heap used", "Resident"),
            memory.series.map { it.name },
        )
        assertEquals(listOf(false, false, true, false, false), memory.series.map { it.dashed })
        assertEquals(listOf(10.0, 1.5), memory.series[0].values())
        assertEquals(listOf(20.0, 2.0), memory.series[1].values())
        assertEquals(listOf(ago(2.seconds) to 8.0), memory.series[2].points)
        assertEquals(listOf(5.0, 0.25), memory.series[3].values())
        assertEquals(listOf(ago(2.seconds) to 100.0), memory.series[4].points)
    }

    @Test
    fun `the threads chart shows the live threads and fits them`() {
        val threads =
            chartsOf(listOf(sample(ago(4.seconds), threads = 31), sample(NOW, threads = 44)), 10.minutes, NOW)
                .threads

        assertEquals(null, threads.yUpper)
        assertEquals(listOf("Live threads"), threads.series.map { it.name })
        assertEquals(listOf(31.0, 44.0), threads.series.single().values())
    }

    @ParameterizedTest
    @CsvSource("0.3, 5.0", "5.0, 5.0", "5.1, 10.0", "12.0, 15.0", "15.0, 15.0")
    fun `the GC chart shows the GC time up to the next multiple of 5, at least 5`(
        largest: Double,
        upper: Double,
    ) {
        val samples =
            listOf(
                sample(ago(6.seconds), gcPercent = null),
                sample(ago(4.seconds), gcPercent = 0.1),
                sample(ago(2.seconds), gcPercent = largest),
            )

        val gc = chartsOf(samples, 10.minutes, NOW).gc

        assertEquals(upper, gc.yUpper)
        assertEquals(listOf("GC time"), gc.series.map { it.name })
        assertEquals(listOf(0.1, largest), gc.series.single().values())
        val largestFirst = listOf(sample(ago(4.seconds), gcPercent = largest), sample(ago(2.seconds), gcPercent = 0.1))
        assertEquals(upper, chartsOf(largestFirst, 10.minutes, NOW).gc.yUpper, "the largest value first")
    }

    @Test
    fun `the GC chart without values goes up to 5`() {
        assertEquals(5.0, chartsOf(listOf(sample(NOW, gcPercent = null)), 10.minutes, NOW).gc.yUpper)
    }

    @Test
    fun `each line has at most 600 points and keeps its spikes`() {
        val samples =
            (0 until 1300).map { i ->
                sample(ago((2 * (1300 - i)).seconds), processCpu = if (i == 777) 95.0 else 1.0, threads = 30 + i % 7)
            }

        val charts = chartsOf(samples, 3.hours, NOW)

        val all = listOf(charts.cpu, charts.memory, charts.threads, charts.gc).flatMap { it.series }
        assertEquals(10, all.size, "every line")
        assertEquals(List(all.size) { 600 }, all.map { it.points.size })
        assertEquals(
            95.0,
            charts.cpu.series[0]
                .values()
                .max(),
        )
    }
}
