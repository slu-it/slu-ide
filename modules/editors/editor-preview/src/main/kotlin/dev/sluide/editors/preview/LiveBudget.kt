package dev.sluide.editors.preview

import java.time.Duration
import kotlin.math.ceil

/**
 * How long a view's live update is expected to take and whether the view updates live at all (ADR 0209). The expected
 * update is the measured time of the view's last live update ([measured]), else the [cost] of its text's length. The
 * view waits for typing to pause for [debounceMillis]: four times the expected update, at least [floor]. An expected
 * or measured update over [limit] turns live updates off ([blocks]) until the text is shorter than 80 % of the length
 * that was too slow; the measurement is forgotten then. Pure; the view calls it on the FX thread.
 */
internal class LiveBudget(
    private val cost: LiveCost,
    floor: Duration = Duration.ofSeconds(1),
    limit: Duration = Duration.ofMillis(500),
) {
    private val floorMillis = floor.toMillis()
    private val limitMillis = limit.toMillis()

    /** The measured time of the last live update, in milliseconds. */
    private var measuredMillis: Long? = null

    /** The length of the text whose update was too slow, while live updates are off. */
    private var blockedAt: Int? = null

    /** The expected live update of a text of [length] characters, in milliseconds. */
    fun expected(length: Int): Double = measuredMillis?.toDouble() ?: cost.millis(length)

    /** How long typing has to pause before a text of [length] characters is shown, in milliseconds. */
    fun debounceMillis(length: Int): Long = maxOf(floorMillis, ceil(4 * expected(length)).toLong())

    /** Whether a text of [length] characters is shown on save only; it turns live updates off or on again. */
    fun blocks(length: Int): Boolean {
        val tooSlow = blockedAt
        if (tooSlow != null) {
            if (length.toLong() * 5 >= tooSlow.toLong() * 4) return true
            blockedAt = null
            measuredMillis = null
        }
        if (expected(length) <= limitMillis) return false
        blockedAt = length
        return true
    }

    /** The live update of a text of [length] characters took [millis] milliseconds. */
    fun measured(
        length: Int,
        millis: Long,
    ) {
        measuredMillis = millis
        if (millis > limitMillis) blockedAt = length
    }
}
