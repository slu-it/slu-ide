package dev.sluide.resourcemonitor.sampling

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DownsampleTest {
    private fun samples(vararg values: Double?) = values.mapIndexed { i, v -> sampleAt(T0.plusSeconds(i * 2L), v) }

    private fun points(
        values: List<JvmSample>,
        maxPoints: Int,
    ): List<Pair<Long, Double>> {
        val downsampled = downsample(values, maxPoints) { it.processCpu }
        return downsampled.map { (time, value) -> (time.epochSecond - T0.epochSecond) to value }
    }

    @Test
    fun `input with at most max points is returned as it is`() {
        assertEquals(listOf(0L to 1.0, 2L to 5.0, 4L to 3.0), points(samples(1.0, 5.0, 3.0), 3))
    }

    @Test
    fun `samples without a value are skipped`() {
        assertEquals(listOf(0L to 1.0, 4L to 3.0), points(samples(1.0, null, 3.0), 3))
    }

    @Test
    fun `each bucket gives its largest value at its time, so a single spike survives`() {
        // 10 values into 3 buckets of 3, 3 and 4: indices 0..2, 3..5, 6..9.
        val values = samples(1.0, 2.0, 1.0, 0.5, 0.5, 99.0, 3.0, 1.0, 7.0, 7.0)

        assertEquals(listOf(2L to 2.0, 10L to 99.0, 16L to 7.0), points(values, 3))
    }

    @Test
    fun `the bucket count is max points, counted after the nulls are skipped`() {
        // 7 values with 2 nulls: 5 left, more than 4, so 4 buckets (sizes 1, 1, 1, 2).
        val values = samples(4.0, null, 3.0, 2.0, null, 1.0, 8.0)

        assertEquals(listOf(0L to 4.0, 4L to 3.0, 6L to 2.0, 12L to 8.0), points(values, 4))
    }

    @Test
    fun `one point is the largest value`() {
        assertEquals(listOf(2L to 5.0), points(samples(1.0, 5.0, 3.0), 1))
    }

    @Test
    fun `max points below one is refused`() {
        val refused = assertFailsWith<IllegalArgumentException> { points(samples(1.0), 0) }

        assertEquals("maxPoints must be at least 1", refused.message)
    }
}
