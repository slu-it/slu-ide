package dev.sluide.editors.preview

import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the driver's bridge keeps: the messages up to the end of the run. */
class OffscreenBridgeTest {
    @Test
    fun `messages are kept in order while the run lasts`() {
        val bridge = OffscreenBridge("in", CompletableFuture())

        bridge.emit("a")
        bridge.emit("b")

        assertEquals("in", bridge.input())
        assertEquals(listOf("a", "b"), bridge.messages.toList())
    }

    @Test
    fun `a message that comes after the run ended is ignored`() {
        val bridge = OffscreenBridge("", CompletableFuture<Unit>().apply { complete(Unit) })

        bridge.emit("late")

        assertEquals(emptyList(), bridge.messages.toList())
    }
}
