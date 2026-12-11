package dev.sluide.editors.core.code

import kotlin.test.Test
import kotlin.test.assertEquals

/** [LatestCount]: only the latest count's result is published, and nothing after closing. */
class LatestCountTest {
    /** Tasks given to the counting thread, run when the test says. */
    private val counting = ArrayDeque<Runnable>()

    /** Tasks given to the FX thread, run when the test says. */
    private val fx = ArrayDeque<Runnable>()
    private val published = mutableListOf<String>()
    private val counted = mutableListOf<String>()
    private val latest = LatestCount(counting::addLast, fx::addLast, ::count) { result: String -> published += result }

    private fun count(snapshot: String) = "counted $snapshot".also { counted += it }

    /** Runs the one task [queue] has. */
    private fun runOne(queue: ArrayDeque<Runnable>) {
        assertEquals(1, queue.size, "one task waits")
        queue.removeFirst().run()
    }

    private fun runAll() {
        while (counting.isNotEmpty() || fx.isNotEmpty()) {
            counting.removeFirstOrNull()?.run()
            fx.removeFirstOrNull()?.run()
        }
    }

    @Test
    fun `a count runs on the executor and is published through the dispatcher`() {
        latest.count("a")
        assertEquals(emptyList(), counted, "not on the caller's thread")

        runOne(counting)
        assertEquals(listOf("counted a"), counted)
        assertEquals(emptyList(), published, "not on the counting thread")
        runOne(fx)
        assertEquals(listOf("counted a"), published)
    }

    @Test
    fun `a count started later drops the result of the earlier one`() {
        latest.count("a")
        latest.count("b")
        runAll()

        assertEquals(listOf("counted b"), published)
    }

    @Test
    fun `a change drops the result counted before it, and the count after it is published`() {
        latest.count("a")
        runOne(counting)
        latest.changed()
        runAll()
        assertEquals(emptyList(), published, "counted from what changed since")

        latest.count("b")
        runAll()
        assertEquals(listOf("counted b"), published)
    }

    @Test
    fun `a count after a change drops the result of the count before the change`() {
        latest.count("a")
        latest.changed()
        latest.count("b")
        runAll()

        assertEquals(listOf("counted b"), published)
    }

    @Test
    fun `closing drops a pending result and counts nothing more`() {
        latest.count("a")
        runOne(counting)
        latest.close()
        runAll()
        assertEquals(emptyList(), published)

        latest.count("b")
        runAll()
        assertEquals(listOf("counted a"), counted, "nothing counted after closing")
        assertEquals(emptyList(), published)
    }
}
