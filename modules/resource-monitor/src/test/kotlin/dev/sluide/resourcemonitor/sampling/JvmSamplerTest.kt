package dev.sluide.resourcemonitor.sampling

import dev.sluide.resourcemonitor.processes.FakeProcesses
import dev.sluide.resourcemonitor.processes.HelperPids
import dev.sluide.resourcemonitor.processes.process
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class JvmSamplerTest {
    private val processes = FakeProcesses()
    private val helpers = HelperPids()
    private var reading = reading()
    private var rssReads = 0

    /** A reading of 4 cores; a `null` [cpu] is the -1 of a platform that does not report it. */
    private fun reading(
        cpu: Duration? = 10.seconds,
        load: Double = 0.25,
        heapMax: Long = 4096,
        gc: List<Long> = listOf(600, 400),
    ) = JvmReading(
        processCpuNanos = cpu?.inWholeNanoseconds ?: -1,
        processors = 4,
        machineCpuLoad = load,
        heapUsed = 1024,
        heapCommitted = 2048,
        heapMax = heapMax,
        nonHeapUsed = 512,
        threads = 42,
        gcMillis = gc,
    )

    private fun sampler(rssEvery: Int = 1) =
        JvmSampler(
            jvm = { reading },
            processes = processes,
            helpers = helpers,
            rss = { ++rssReads * 100L },
            rssEvery = rssEvery,
        )

    @Test
    fun `the first sample has the memory, threads and machine load, but no shares of an interval`() {
        assertEquals(
            JvmSample(
                time = T0,
                processCpu = null,
                childrenCpu = null,
                machineCpu = 25.0,
                heapUsed = 1024,
                heapCommitted = 2048,
                heapMax = 4096,
                nonHeapUsed = 512,
                rss = 100,
                threads = 42,
                gcPercent = null,
            ),
            sampler().sample(T0),
        )
    }

    @Test
    fun `own cpu is the cpu time delta over interval and cores, gc the collection time over the interval`() {
        val sampler = sampler()
        reading = reading(gc = listOf(600, -1, 400))
        sampler.sample(T0)
        reading = reading(cpu = 14.seconds, gc = listOf(650, -1, 450))

        val sample = sampler.sample(T0.plusSeconds(2))

        // 4 s of CPU in 2 s on 4 cores; 100 ms of GC in 2 s (the collector without a time left out).
        assertEquals(50.0 to 5.0, sample.processCpu to sample.gcPercent)
    }

    @Test
    fun `values the platform does not report are empty, and so are the shares measured from them`() {
        val sampler = sampler()
        val reported = sampler.sample(T0)
        reading = reading(cpu = null, load = -1.0, heapMax = -1, gc = listOf(-1, -1))
        val unreported = sampler.sample(T0.plusSeconds(2))
        reading = reading(cpu = 14.seconds, load = Double.NaN, gc = listOf(700, 500))

        val reportedAgain = sampler.sample(T0.plusSeconds(4))

        assertEquals(listOf(25.0, 4096.0), listOf(reported.machineCpu, reported.heapMax?.toDouble()))
        assertEquals(
            listOf(null, null, null, null),
            listOf(unreported.processCpu, unreported.machineCpu, unreported.heapMax, unreported.gcPercent),
        )
        assertEquals(
            listOf(null, null, null),
            listOf(reportedAgain.processCpu, reportedAgain.machineCpu, reportedAgain.gcPercent),
        )
    }

    @Test
    fun `zero is a value`() {
        val sampler = sampler()
        reading = reading(cpu = Duration.ZERO, load = 0.0, heapMax = 0, gc = listOf(0))
        val first = sampler.sample(T0)
        reading = reading(cpu = 2.seconds, load = 0.0, heapMax = 0, gc = listOf(100))

        val second = sampler.sample(T0.plusSeconds(2))

        assertEquals(listOf(0.0, 0.0), listOf(first.machineCpu, first.heapMax?.toDouble()))
        assertEquals(listOf(25.0, 5.0), listOf(second.processCpu, second.gcPercent))
    }

    @Test
    fun `no time since the previous sample gives no shares of an interval, the next is measured from it`() {
        val sampler = sampler()
        processes.listed = listOf(process(11, cpuTime = 1.seconds))
        sampler.sample(T0)
        reading = reading(cpu = 11.seconds, gc = listOf(2000))
        processes.listed = listOf(process(11, cpuTime = 2.seconds))

        val same = sampler.sample(T0)
        reading = reading(cpu = 13.seconds, gc = listOf(2200))
        processes.listed = listOf(process(11, cpuTime = 4.seconds))
        val next = sampler.sample(T0.plusSeconds(2))

        assertEquals(listOf(null, null, null), listOf(same.processCpu, same.childrenCpu, same.gcPercent))
        assertEquals(listOf(25.0, 25.0, 10.0), listOf(next.processCpu, next.childrenCpu, next.gcPercent))
    }

    @Test
    fun `children cpu sums the cpu time of descendants since the previous sample, without helpers, over all cores`() {
        val sampler = sampler()
        processes.listed =
            listOf(
                process(11, cpuTime = 1.seconds),
                process(12, cpuTime = 5.seconds),
                process(13, parentPid = 12, cpuTime = 5.seconds),
            )
        helpers.add(12)
        assertNull(sampler.sample(T0).childrenCpu)
        // 11 used 2 s and 14 started since and used 2 s; the helper 12 and its child 13 used 10 s each.
        processes.listed =
            listOf(
                process(11, cpuTime = 3.seconds),
                process(12, cpuTime = 15.seconds),
                process(13, parentPid = 12, cpuTime = 15.seconds),
                process(14, cpuTime = 2.seconds),
            )

        val sample = sampler.sample(T0.plusSeconds(2))

        assertEquals(50.0, sample.childrenCpu)
    }

    @Test
    fun `children cpu is zero without children`() {
        val sampler = sampler()
        sampler.sample(T0)

        assertEquals(0.0, sampler.sample(T0.plusSeconds(2)).childrenCpu)
    }

    @Test
    fun `the own rss is read every sample, or every third sample and held in between`() {
        val everySample = sampler(rssEvery = 1)
        val everyThird = sampler(rssEvery = 3)

        val every = (0L..3).map { everySample.sample(T0.plusSeconds(it * 2)).rss }
        rssReads = 0
        val third = (0L..6).map { everyThird.sample(T0.plusSeconds(it * 2)).rss }

        assertEquals(listOf(100L, 200L, 300L, 400L), every)
        assertEquals(listOf(100L, 100L, 100L, 200L, 200L, 200L, 300L), third)
    }

    @ParameterizedTest
    @CsvSource("Mac OS X, 3", "Linux, 1", "Windows 11, 1")
    fun `macOS reads the own rss every third sample, other systems every sample`(
        osName: String,
        every: Int,
    ) {
        assertEquals(every, rssEveryFor(osName))
    }

    @Test
    fun `the default sampler reads the own rss of this JVM`() {
        val osName = System.getProperty("os.name")
        assumeTrue(osName.startsWith("Linux") || osName.startsWith("Mac"), "RSS is read on Linux and macOS only")

        val rss = JvmSampler().sample(T0).rss

        assertTrue(rss != null && rss > 1024 * 1024, "a JVM holds more than a MiB, was $rss")
    }

    @Test
    fun `the management beans give the JVM's counters`() {
        val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
        val collectors = ManagementFactory.getGarbageCollectorMXBeans()
        System.gc()
        os.cpuLoad
        busyAllCores(500.milliseconds)
        val cpuBefore = os.processCpuTime
        val gcBefore = collectors.map { it.collectionTime }

        val real = ManagementJvmSource.read()

        val gcAfter = collectors.map { it.collectionTime }
        assertTrue(real.processCpuNanos in cpuBefore..os.processCpuTime, "process CPU ${real.processCpuNanos}")
        assertTrue(real.machineCpuLoad > 0, "all cores were busy, load ${real.machineCpuLoad}")
        assertEquals(Runtime.getRuntime().availableProcessors(), real.processors)
        assertEquals(ManagementFactory.getMemoryMXBean().heapMemoryUsage.max, real.heapMax)
        assertTrue(
            real.heapUsed > 0 && real.heapCommitted >= real.heapUsed,
            "heap ${real.heapUsed} of ${real.heapCommitted}",
        )
        assertTrue(real.nonHeapUsed > 0, "non-heap ${real.nonHeapUsed}")
        assertTrue(real.threads >= 1, "threads ${real.threads}")
        assertEquals(collectors.size, real.gcMillis.size)
        for (i in collectors.indices) {
            assertTrue(
                real.gcMillis[i] in gcBefore[i]..gcAfter[i],
                "GC time ${real.gcMillis} between $gcBefore and $gcAfter",
            )
        }
    }

    private fun busyAllCores(duration: Duration) {
        val end = System.nanoTime() + duration.inWholeNanoseconds
        val threads =
            (1..Runtime.getRuntime().availableProcessors()).map {
                Thread.ofPlatform().start {
                    var x = 0L
                    while (System.nanoTime() < end) x += 1
                    check(x >= 0)
                }
            }
        threads.forEach { it.join() }
    }
}
