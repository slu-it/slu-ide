package dev.sluide.editors.preview

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When a tile's snapshot is taken. */
internal class ElementRasterizerTest {
    // Opaque black and opaque blue; red that is fully transparent.
    private val black = 0xff000000.toInt()
    private val blue = 0xff0000ff.toInt()
    private val clear = 0x00ff0000

    private fun hash(vararg pixels: Int) = tileSnapshot(pixels, pixels.size, null, 3).hash

    private fun settled(
        previous: Int?,
        vararg pixels: Int,
        pulses: Int = 4,
    ) = tileSnapshot(pixels, pixels.size, previous, pulses).settled

    @Test
    fun `a first snapshot is not settled`() {
        assertFalse(settled(null, black, blue))
    }

    @Test
    fun `two equal snapshots are settled`() {
        assertTrue(settled(hash(black, black), black, black))
        assertTrue(settled(hash(clear, blue), clear, blue))
        assertTrue(settled(hash(blue, clear), blue, clear))
    }

    @Test
    fun `a snapshot that differs in any pixel is not settled`() {
        assertFalse(settled(hash(black, blue), blue, blue))
        assertFalse(settled(hash(black, blue), black, black))
    }

    @Test
    fun `two equal blank snapshots are not settled`() {
        assertFalse(settled(hash(clear, clear), clear, clear))
    }

    @Test
    fun `anything is settled at the last pulse, not before`() {
        assertFalse(settled(null, clear, pulses = MAX_PULSES - 1))
        assertTrue(settled(null, clear, pulses = MAX_PULSES))
        assertTrue(settled(null, black, pulses = MAX_PULSES))
    }

    @Test
    fun `only the pixels of the tile count`() {
        // The buffer of an edge tile holds more than the tile: what is left of the tile before.
        val previous = tileSnapshot(intArrayOf(clear, blue), 1, null, 3).hash

        assertFalse(tileSnapshot(intArrayOf(clear, black), 1, previous, 4).settled, "blank")
        assertTrue(tileSnapshot(intArrayOf(black, blue), 1, hash(black), 4).settled)
    }
}
