package dev.sluide.editors.core.code

import java.lang.ref.WeakReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoundedChangeQueueTest {
    @Test
    fun `keeps the last capacity changes, undone and redone in order`() {
        val queue = BoundedChangeQueue<String>(3)
        listOf("a", "b", "c", "d", "e").forEach { queue.push(it) }

        assertEquals(listOf("e", "d", "c"), List(3) { queue.prev() })
        assertFalse(queue.hasPrev(), "a and b are forgotten")
        assertEquals(listOf("c", "d", "e"), List(3) { queue.next() })
        assertFalse(queue.hasNext())
    }

    @Test
    fun `a new change drops the changes undone before it`() {
        val queue = BoundedChangeQueue<String>(3)
        queue.push("a")
        queue.push("b")
        queue.prev()

        queue.push("c")

        assertFalse(queue.hasNext())
        assertEquals("c", queue.prev())
        assertEquals("a", queue.prev())
    }

    @Test
    fun `an empty push after an undo drops what could be redone, as UndoFX does for a merge that cancels out`() {
        val queue = BoundedChangeQueue<String>(3)
        queue.push("a")
        val afterA = queue.currentPosition
        queue.push("b")
        queue.prev()

        queue.push()

        assertFalse(queue.hasNext())
        assertEquals(afterA, queue.currentPosition)
        assertEquals("a", queue.prev())
    }

    @Test
    fun `an empty queue has nothing to undo or redo`() {
        val queue = BoundedChangeQueue<String>(3)

        assertFailsWith<NoSuchElementException> { queue.peekPrev() }
        assertFailsWith<NoSuchElementException> { queue.peekNext() }
    }

    @Test
    fun `the capacity must be positive`() {
        val error = assertFailsWith<IllegalArgumentException> { BoundedChangeQueue<String>(0) }
        assertEquals("capacity must be positive", error.message)
        BoundedChangeQueue<String>(1).push("a")
    }

    @Test
    fun `forgetting the history keeps what can be redone`() {
        val queue = BoundedChangeQueue<String>(3)
        queue.push("a")
        queue.push("b")
        queue.prev()

        queue.forgetHistory()

        assertFalse(queue.hasPrev())
        assertEquals("b", queue.next())
    }

    @Test
    fun `a position is the same after undoing and redoing back to it, and invalid once its change is forgotten`() {
        val queue = BoundedChangeQueue<String>(2)
        val empty = queue.currentPosition
        queue.push("a")
        val afterA = queue.currentPosition
        queue.push("b")
        assertNotEquals(afterA, queue.currentPosition)

        queue.prev()
        assertEquals(afterA, queue.currentPosition)
        queue.next()
        assertTrue(afterA.isValid)
        assertTrue(empty.isValid)

        queue.push("c")
        assertFalse(empty.isValid, "a, the change after the empty start, is forgotten")
        assertTrue(afterA.isValid, "a stays the start of the history: the position before b")

        val beforeForgetting = queue.currentPosition
        queue.forgetHistory()
        assertFalse(afterA.isValid)
        assertTrue(queue.currentPosition.isValid)
        assertEquals(beforeForgetting, queue.currentPosition, "a mark set before stays where it was")
        assertEquals(beforeForgetting.hashCode(), queue.currentPosition.hashCode())
    }

    @Test
    fun `positions are only equal to positions of the same queue`() {
        val one = BoundedChangeQueue<String>(2)
        val other = BoundedChangeQueue<String>(2)
        one.push("a")
        other.push("a")

        assertNotEquals(one.currentPosition, other.currentPosition, "the same revision in another queue")
        assertNotEquals<Any>(one.currentPosition, "a")
    }

    @Test
    fun `lets go of the changes it forgets, so they hold no text`() {
        val queue = BoundedChangeQueue<Any>(3)
        val evicted = pushNew(queue)
        pushNew(queue)
        pushNew(queue)
        val undone = pushNew(queue)
        queue.prev()
        // Replaces the undone change without evicting it: three changes are kept.
        pushNew(queue)
        awaitCollected(undone, "undone and replaced by a new change")
        val forgotten = pushNew(queue)
        queue.forgetHistory()

        awaitCollected(evicted, "evicted by newer changes")
        awaitCollected(forgotten, "forgotten with the history")
    }

    private fun pushNew(queue: BoundedChangeQueue<Any>): WeakReference<Any> {
        val change = Any()
        queue.push(change)
        return WeakReference(change)
    }

    private fun awaitCollected(
        change: WeakReference<Any>,
        why: String,
    ) {
        // Poll with a deadline: one System.gc() is only a request.
        val deadline = System.nanoTime() + 5_000_000_000
        while (change.get() != null && System.nanoTime() < deadline) {
            System.gc()
            Thread.sleep(10)
        }
        assertNull(change.get(), why)
    }
}
