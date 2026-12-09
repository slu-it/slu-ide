package dev.sluide.editors.preview

import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

/**
 * The pages a view builds off the FX thread: each [request] builds on [worker] and hands the page to [fx], unless a
 * newer request or [cancel] came first; then a queued build is skipped and a finished one dropped. Request and cancel
 * on the [fx] thread.
 */
internal class PageBuilds(
    private val worker: Executor,
    private val fx: Executor,
    private val clock: () -> Long = System::nanoTime,
) {
    /** The number of the newest request; a build or result of an older one is dropped. */
    private val newest = AtomicLong()

    /**
     * Builds a page with [build] on the worker and calls [apply] with it and the [clock]'s time the build started on
     * the FX thread, or [fail] with what [build] threw, errors too (a library that fails to start, a deep input);
     * neither once a newer request or [cancel] came.
     */
    fun request(
        build: () -> BuiltPage,
        apply: (page: BuiltPage, startedNanos: Long) -> Unit,
        fail: (Throwable) -> Unit,
    ) {
        val request = newest.incrementAndGet()
        worker.execute {
            // A newer request is queued behind this one.
            if (newest.get() != request) return@execute
            val started = clock()
            val page =
                try {
                    build()
                } catch (e: Throwable) {
                    fx.execute { if (newest.get() == request) fail(e) }
                    return@execute
                }
            fx.execute { if (newest.get() == request) apply(page, started) }
        }
    }

    /** Drops every build requested so far and its result. */
    fun cancel() {
        newest.incrementAndGet()
    }

    /** Runs [task] on the worker once the builds requested so far are done or skipped. */
    fun afterBuilds(task: () -> Unit) = worker.execute(task)
}
