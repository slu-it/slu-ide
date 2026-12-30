package dev.sluide.osnotifications

import com.sun.jna.CallbackReference
import com.sun.jna.Memory
import com.sun.jna.Pointer
import kotlin.test.Test
import kotlin.test.assertEquals

/** The block layout without the Objective-C runtime, so on every system; macOS calling one is in UserNotificationsTest. */
class GlobalBlockTest {
    private val received = mutableListOf<Pair<Pointer?, Long>>()

    private val callback =
        object : PresentationBlock {
            override fun invoke(
                block: Pointer?,
                options: Long,
            ) {
                received += block to options
            }
        }

    @Test
    fun `a global block literal has the 64-bit layout of the blocks ABI`() {
        val isa = Memory(8)

        val block = GlobalBlock(callback, isa).pointer

        assertEquals(isa, block.getPointer(0))
        assertEquals(1 shl 28, block.getInt(8))
        assertEquals(0, block.getInt(12))
        assertEquals(CallbackReference.getFunctionPointer(callback), block.getPointer(16))
        val descriptor = block.getPointer(24)
        assertEquals(0L, descriptor.getLong(0))
        assertEquals(32L, descriptor.getLong(8))
    }

    @Test
    fun `a block is called through its invoke function with itself first`() {
        val block = GlobalBlock(callback, Memory(8)).pointer

        callBlock(block, 24L)

        assertEquals(listOf<Pair<Pointer?, Long>>(block to 24L), received)
    }
}
