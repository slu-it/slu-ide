package dev.sluide.jsonschema.validate

/**
 * The pattern budget and the cancel of the validation that is running on this thread. A compiled schema and its
 * regex factory are shared by every validation, so the run comes in through a thread-local set around the library
 * call. The patterns of one run share [budgetMillis] of matching time; when it is used up, or [cancelled] turns true,
 * every pattern passes for the rest of the run. The library runs on one thread, so the run needs no locks.
 */
internal class PatternRun(
    val cancelled: () -> Boolean,
    budgetMillis: Long,
) {
    private var remainingNanos = budgetMillis * NANOS_PER_MILLI

    fun remainingNanos() = remainingNanos

    fun spend(nanos: Long) {
        remainingNanos -= nanos
    }

    fun exhausted() = remainingNanos <= 0

    /** Whether the run has no more matching to give: its budget is used up or it is cancelled. */
    fun over() = exhausted() || cancelled()

    companion object {
        private const val NANOS_PER_MILLI = 1_000_000L
        private val running = ThreadLocal<PatternRun?>()

        /** The run of this thread, null outside [around]. */
        fun current(): PatternRun? = running.get()

        /** Runs [block] with [run] as this thread's run and puts the earlier one back afterwards. */
        fun <T> around(
            run: PatternRun,
            block: () -> T,
        ): T {
            val before = running.get()
            running.set(run)
            try {
                return block()
            } finally {
                if (before == null) running.remove() else running.set(before)
            }
        }
    }
}
