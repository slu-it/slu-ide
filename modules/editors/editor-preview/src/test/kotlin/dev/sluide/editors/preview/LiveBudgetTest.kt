package dev.sluide.editors.preview

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The expected live update, the debounce and when live updates go off and on again. */
class LiveBudgetTest {
    @ParameterizedTest
    @CsvSource("MORPH, 28.0", "SWAP, 955.0", "RELOAD, 45.0", "LOAD, 45.0", "none, 45.0", nullValues = ["none"])
    fun `a text of 10000 characters is expected to take its mechanism's estimate`(
        update: LiveUpdate?,
        millis: Double,
    ) {
        assertEquals(millis, LiveBudget(LiveCost.of(update)).expected(10_000), 1e-9)
    }

    @Test
    fun `a preview's own cost replaces its mechanism's`() {
        assertEquals(31.0, LiveBudget(LiveCost(25.0, 0.6)).expected(10_000), 1e-9)
    }

    @Test
    fun `the measured update replaces the estimate, for any length`() {
        val budget = LiveBudget(LiveCost.SWAP)

        budget.measured(10_000, 120)

        assertEquals(120.0, budget.expected(10_000))
        assertEquals(120.0, budget.expected(1))
    }

    @ParameterizedTest
    @CsvSource("100, 1000", "250, 1000", "251, 1004", "400, 1600")
    fun `the debounce is four times the expected update, at least the floor`(
        measured: Long,
        debounce: Long,
    ) {
        val budget = LiveBudget(LiveCost.RELOAD)
        budget.measured(1000, measured)

        assertEquals(debounce, budget.debounceMillis(1000))
    }

    @Test
    fun `the debounce rounds a fraction of the estimate up and takes the floor it is given`() {
        // RELOAD: 20 + 2.5 * 100_001 / 1000 = 270.0025 ms, four times 1080.01.
        assertEquals(1081, LiveBudget(LiveCost.RELOAD).debounceMillis(100_001))
        assertEquals(80, LiveBudget(LiveCost.RELOAD, floor = Duration.ofMillis(80)).debounceMillis(0))
    }

    @Test
    fun `an estimate over the limit turns live updates off, one at the limit does not`() {
        // RELOAD: 20 + 2.5 * 192_000 / 1000 = 500 ms.
        assertFalse(LiveBudget(LiveCost.RELOAD).blocks(192_000))
        assertTrue(LiveBudget(LiveCost.RELOAD).blocks(192_001))
        assertTrue(LiveBudget(LiveCost.RELOAD, limit = Duration.ofMillis(20)).blocks(1), "the limit it is given")
    }

    @Test
    fun `a measured update over the limit turns live updates off, one at the limit does not`() {
        val atLimit = LiveBudget(LiveCost.RELOAD).apply { measured(1000, 500) }
        val over = LiveBudget(LiveCost.RELOAD).apply { measured(1000, 501) }

        assertFalse(atLimit.blocks(1000))
        assertTrue(over.blocks(1000))
        assertTrue(over.blocks(900), "while the measurement holds, also a little shorter")
    }

    @Test
    fun `after a measured update too slow, a text under 80 percent of the measured length is live at once`() {
        val budget = LiveBudget(LiveCost.RELOAD)

        budget.measured(10_000, 501)

        assertFalse(budget.blocks(7_999), "under 80 % of the measured length")
    }

    @Test
    fun `live updates go on again under 80 percent of the length that was too slow, forgetting the measurement`() {
        val budget = LiveBudget(LiveCost.RELOAD)
        budget.measured(10_000, 501)

        assertTrue(budget.blocks(10_000))
        assertTrue(budget.blocks(8_000), "at 80 %")
        assertFalse(budget.blocks(7_999), "under 80 %")
        assertEquals(LiveBudget(LiveCost.RELOAD).expected(7_999), budget.expected(7_999), "the estimate again")
        assertFalse(budget.blocks(9_000), "on until an update is too slow again")
    }

    @Test
    fun `an estimate too slow keeps live updates off until 80 percent of its length, though shorter ones fit`() {
        val budget = LiveBudget(LiveCost.RELOAD)

        assertTrue(budget.blocks(200_000))
        // 20 + 2.5 * 190 = 495 ms: fits, but is not under 80 % of 200_000.
        assertTrue(budget.blocks(190_000))
        assertTrue(budget.blocks(160_000), "at 80 %")
        assertFalse(budget.blocks(159_999))
    }
}
