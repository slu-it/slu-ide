package dev.sluide.testruns.process

/**
 * Hands lines read on another thread ([offer]) to [onLines] on the JavaFX thread ([dispatch]) in batches: lines that
 * arrive while a batch waits join it, so thousands of lines read quickly post few steps.
 */
internal class LineBatches(
    private val dispatch: (Runnable) -> Unit,
    private val onLines: (List<String>) -> Unit,
) {
    private val lock = Any()

    /** The lines read and not yet handed over; guarded by [lock]. */
    private var pending = ArrayList<String>()

    /** Whether a step that takes [pending] is posted and has not run yet; guarded by [lock]. */
    private var posted = false

    /** Adds [line] to the waiting batch, or posts a new one; called by the reading thread. */
    fun offer(line: String) {
        synchronized(lock) {
            pending += line
            if (posted) return
            posted = true
        }
        dispatch(Runnable(::handOver))
    }

    /** JavaFX thread: hands the pending lines over. */
    private fun handOver() {
        val lines =
            synchronized(lock) {
                posted = false
                pending.also { pending = ArrayList() }
            }
        // Never empty: a step is posted only with a line, and only this step takes them.
        onLines(lines)
    }
}
