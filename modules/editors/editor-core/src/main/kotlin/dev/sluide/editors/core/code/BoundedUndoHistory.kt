package dev.sluide.editors.core.code

import org.fxmisc.undo.UndoManager
import org.fxmisc.undo.UndoManagerFactory
import org.fxmisc.undo.impl.ChangeQueue
import org.fxmisc.undo.impl.MultiChangeUndoManagerImpl
import org.fxmisc.undo.impl.UndoManagerImpl
import org.reactfx.EventStream
import java.time.Duration
import java.util.Optional
import java.util.function.BiFunction
import java.util.function.Consumer
import java.util.function.Function
import java.util.function.Predicate

/** Undo managers that keep the last [capacity] steps, in a [BoundedChangeQueue]. */
internal class BoundedUndoHistory(
    private val capacity: Int,
) : UndoManagerFactory {
    override fun <C> createSingleChangeUM(
        changeStream: EventStream<C>,
        invert: Function<in C, out C>,
        apply: Consumer<C>,
        merge: BiFunction<C, C, Optional<C>>,
        isIdentity: Predicate<C>,
        preventMergeDelay: Duration?,
    ): UndoManager<C> =
        UndoManagerImpl(BoundedChangeQueue(capacity), invert, apply, merge, isIdentity, changeStream, preventMergeDelay)

    override fun <C> createMultiChangeUM(
        changeStream: EventStream<List<C>>,
        invert: Function<in C, out C>,
        apply: Consumer<List<C>>,
        merge: BiFunction<C, C, Optional<C>>,
        isIdentity: Predicate<C>,
        preventMergeDelay: Duration?,
    ): UndoManager<List<C>> =
        MultiChangeUndoManagerImpl(
            BoundedChangeQueue(capacity),
            invert,
            apply,
            merge,
            isIdentity,
            changeStream,
            preventMergeDelay,
        )
}

/**
 * The changes of an undo history, at most [capacity]: pushing one more forgets the oldest. Like UndoFX's
 * `FixedSizeChangeQueue`, whose positions it copies, except that it lets go of every change it forgets (evicted, undone
 * and replaced, or forgotten with the history): that one keeps them in its array after [forgetHistory], so a wiped
 * text would stay in memory.
 */
internal class BoundedChangeQueue<C>(
    private val capacity: Int,
) : ChangeQueue<C> {
    private class Revised<C>(
        val change: C,
        val revision: Long,
    )

    /** The changes, oldest first; those before [current] can be undone, the others redone. */
    private val changes = ArrayList<Revised<C>>()
    private var current = 0
    private var revision = 0L

    /** The revision of the position before the oldest change kept. */
    private var startRevision = 0L

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    override fun hasNext() = current < changes.size

    override fun hasPrev() = current > 0

    override fun peekNext(): C = if (hasNext()) changes[current].change else throw NoSuchElementException()

    override fun next(): C = peekNext().also { current++ }

    override fun peekPrev(): C = if (hasPrev()) changes[current - 1].change else throw NoSuchElementException()

    override fun prev(): C = peekPrev().also { current-- }

    override fun push(vararg changes: C) {
        this.changes.subList(current, this.changes.size).clear()
        for (change in changes) this.changes += Revised(change, ++revision)
        val over = this.changes.size - capacity
        if (over > 0) {
            startRevision = this.changes[over - 1].revision
            this.changes.subList(0, over).clear()
        }
        current = this.changes.size
    }

    override fun forgetHistory() {
        startRevision = revisionAt(current)
        changes.subList(0, current).clear()
        current = 0
    }

    override fun getCurrentPosition(): ChangeQueue.QueuePosition = Position(revisionAt(current))

    /** The revision of the position after [index] changes. */
    private fun revisionAt(index: Int) = if (index == 0) startRevision else changes[index - 1].revision

    private inner class Position(
        private val revision: Long,
    ) : ChangeQueue.QueuePosition {
        val queue get() = this@BoundedChangeQueue

        override fun isValid() = revision == startRevision || changes.any { it.revision == revision }

        override fun equals(other: Any?) =
            other is BoundedChangeQueue<*>.Position && other.queue === queue && other.revision == revision

        override fun hashCode() = revision.hashCode()
    }
}
