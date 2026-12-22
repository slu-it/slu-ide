package dev.sluide.pythontests.editor

import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.time.Duration

/** An executor whose tasks wait until a test runs them, in the order the test picks. */
internal class HeldExecutor : AbstractExecutorService() {
    val tasks = mutableListOf<Runnable>()
    private var shut = false

    override fun execute(command: Runnable) {
        if (shut) throw java.util.concurrent.RejectedExecutionException()
        tasks += command
    }

    fun runAll() {
        while (tasks.isNotEmpty()) tasks.removeFirst().run()
    }

    override fun shutdown() {
        shut = true
    }

    override fun shutdownNow(): List<Runnable> {
        shut = true
        return tasks.toList().also { tasks.clear() }
    }

    override fun isShutdown() = shut

    override fun isTerminated() = shut

    override fun awaitTermination(
        timeout: Long,
        unit: TimeUnit,
    ) = true
}

/** A delay that passes when the test says so. */
internal class HeldDelays {
    class Delay(
        val length: Duration,
        val action: () -> Unit,
    ) {
        var cancelled = false
    }

    val started = mutableListOf<Delay>()

    val schedule: (Duration, () -> Unit) -> AutoCloseable = { length, action ->
        val delay = Delay(length, action)
        started += delay
        AutoCloseable { delay.cancelled = true }
    }

    val waiting: List<Delay> get() = started.filterNot { it.cancelled }

    fun pass() {
        val due = waiting
        started.clear()
        due.forEach { it.action() }
    }
}
