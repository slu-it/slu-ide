package dev.sluide.editors.preview

import java.util.ArrayDeque
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Building pages off the FX thread: the newest request wins. */
class PageBuildsTest {
    /** Runs its tasks only when the test says so, in order; what a task throws it keeps, as the build thread logs it. */
    private class Queue : Executor {
        private val tasks = ArrayDeque<Runnable>()
        val thrown = mutableListOf<Throwable>()

        override fun execute(command: Runnable) {
            tasks += command
        }

        fun runAll() {
            while (tasks.isNotEmpty()) {
                try {
                    tasks.poll().run()
                } catch (t: Throwable) {
                    thrown += t
                }
            }
        }

        val isEmpty get() = tasks.isEmpty()
    }

    private val worker = Queue()
    private val fx = Queue()
    private var now = 0L
    private val builds = PageBuilds(worker, fx) { now }

    private val built = mutableListOf<String>()
    private val applied = mutableListOf<String>()
    private val failed = mutableListOf<String>()

    private fun request(
        name: String,
        fails: Boolean = false,
        error: Throwable? = null,
    ) = builds.request(
        {
            built += name
            if (error != null) throw error
            if (fails) throw IllegalStateException(name)
            BuiltPage(name, "", "")
        },
        { page, started -> applied += "${page.html} $started" },
        { failed += it.message.orEmpty() },
    )

    @Test
    fun `a request is built on the worker and applied on the FX thread with the time its build started`() {
        request("a")
        assertEquals(emptyList(), built, "not before the worker runs")

        now = 7
        worker.runAll()
        now = 9
        assertEquals(emptyList(), applied, "not before the FX thread runs")
        fx.runAll()

        assertEquals(listOf("a"), built)
        assertEquals(listOf("a 7"), applied)
    }

    @Test
    fun `of two requests queued together only the newer is built`() {
        request("old")
        request("new")

        worker.runAll()
        fx.runAll()

        assertEquals(listOf("new"), built)
        assertEquals(listOf("new 0"), applied)
    }

    @Test
    fun `a page built before a newer request is not applied`() {
        request("old")
        worker.runAll()
        request("new")

        fx.runAll()
        assertEquals(emptyList(), applied, "the old one dropped")
        worker.runAll()
        fx.runAll()

        assertEquals(listOf("new 0"), applied)
    }

    @Test
    fun `cancel skips a queued build and drops a finished one`() {
        request("queued")
        builds.cancel()
        worker.runAll()
        assertEquals(emptyList(), built)

        request("finished")
        worker.runAll()
        builds.cancel()
        fx.runAll()

        assertEquals(listOf("finished"), built)
        assertEquals(emptyList(), applied)
    }

    @Test
    fun `a failed build is reported on the FX thread unless a newer request came`() {
        request("broken", fails = true)
        worker.runAll()
        assertEquals(emptyList(), failed, "not before the FX thread runs")
        fx.runAll()
        assertEquals(listOf("broken"), failed)

        request("outdated", fails = true)
        worker.runAll()
        request("new")
        fx.runAll()
        assertEquals(listOf("broken"), failed)
        assertEquals(emptyList(), applied)
    }

    @Test
    fun `an error of a build, such as a library that fails to start, is reported too`() {
        request("library", error = ExceptionInInitializerError("no library"))

        worker.runAll()
        fx.runAll()

        assertEquals(listOf("no library"), failed)
    }

    @Test
    fun `a task after the builds runs on the worker after them`() {
        val order = mutableListOf<String>()
        builds.request({ BuiltPage("", "", "").also { order += "build" } }, { _, _ -> }, {})
        builds.afterBuilds { order += "task" }

        assertTrue(order.isEmpty(), "not on the caller's thread")
        worker.runAll()

        assertEquals(listOf("build", "task"), order)
        assertTrue(fx.isEmpty.not(), "the build's result still goes to the FX thread")
    }
}
