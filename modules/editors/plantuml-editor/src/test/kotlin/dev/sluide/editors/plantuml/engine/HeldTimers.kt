package dev.sluide.editors.plantuml.engine

import java.util.Collections
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Keeps the timers instead of running them: the test fires them itself. */
internal class HeldTimers : ScheduledThreadPoolExecutor(1, { Thread(it).apply { isDaemon = true } }) {
    val held: MutableList<Runnable> = Collections.synchronizedList(mutableListOf())

    override fun schedule(
        command: Runnable,
        delay: Long,
        unit: TimeUnit,
    ): ScheduledFuture<*> {
        held += command
        return super.schedule({}, 1, TimeUnit.DAYS)
    }
}
