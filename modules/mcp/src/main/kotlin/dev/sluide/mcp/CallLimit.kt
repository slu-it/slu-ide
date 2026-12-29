package dev.sluide.mcp

/**
 * At most [max] tool calls per session within any [windowNanos] (a sliding window, ADR 0220). Only calls that passed
 * count, so a client that keeps calling while refused gets through again as soon as its oldest passed call is older
 * than the window. Thread-safe.
 */
internal class CallLimit(
    private val max: Int = 20,
    private val windowNanos: Long = 10_000_000_000,
    private val clock: () -> Long = System::nanoTime,
) {
    /** The times of the calls that passed within the window, oldest first, per session. */
    private val passed = HashMap<McpSessionId, ArrayDeque<Long>>()

    /** How many sessions have calls within the window. */
    internal val trackedSessions: Int
        @Synchronized get() = passed.size

    /** Whether [session] may make a call now; a call it may make counts towards its limit. */
    @Synchronized
    fun tryCall(session: McpSessionId): Boolean {
        val now = clock()
        // Sessions whose calls all left the window are dropped, so ended sessions are not kept.
        passed.values.forEach { times ->
            while (times.isNotEmpty() &&
                now - times.first() >= windowNanos
            ) {
                times.removeFirst()
            }
        }
        passed.values.removeIf { it.isEmpty() }
        val times = passed.getOrPut(session) { ArrayDeque() }
        if (times.size >= max) return false
        times.addLast(now)
        return true
    }
}
