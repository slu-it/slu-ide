package dev.sluide.resourcemonitor.sampling

import java.time.Instant

/**
 * At most [maxPoints] points of [value] over [samples], so that a chart of a long span still shows every spike.
 *
 * Samples whose value is `null` are skipped first. When at most [maxPoints] remain, they are returned as they are;
 * otherwise they are split in order into [maxPoints] buckets of equal count (the sizes differ by one at most), and each
 * bucket gives its largest value at the time of that value (the first one on a tie).
 */
internal fun downsample(
    samples: List<JvmSample>,
    maxPoints: Int,
    value: (JvmSample) -> Double?,
): List<Pair<Instant, Double>> {
    require(maxPoints >= 1) { "maxPoints must be at least 1" }
    val points = samples.mapNotNull { sample -> value(sample)?.let { sample.time to it } }
    if (points.size <= maxPoints) return points
    return (0 until maxPoints).map { bucket ->
        val from = bucket * points.size / maxPoints
        val to = (bucket + 1) * points.size / maxPoints
        var largest = points[from]
        for (i in from + 1 until to) {
            if (points[i].second > largest.second) largest = points[i]
        }
        largest
    }
}
