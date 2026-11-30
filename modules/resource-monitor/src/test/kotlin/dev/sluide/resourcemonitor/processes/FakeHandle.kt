package dev.sluide.resourcemonitor.processes

import java.time.Duration
import java.time.Instant
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.stream.Stream

/**
 * A process handle that ends on `destroy()` unless it [ignoresTerm] (like a shell with `trap "" TERM`), and always on
 * `destroyForcibly()` or once the process it [waitsFor] ended (like a shell in `wait`). Its descendants come children
 * first, then theirs, as the JDK's `descendants()` gives them. Every destroy call is written to [calls].
 */
internal class FakeHandle(
    private val pid: Long,
    private val start: Instant? = START,
    private val command: String = "/usr/bin/sleep",
    private val ignoresTerm: Boolean = false,
    private val calls: MutableList<String>,
    private val children: List<FakeHandle> = emptyList(),
    private val waitsFor: FakeHandle? = null,
    /** `destroyForcibly()` fails and returns false, as for a process of another user. */
    private val refusesKill: Boolean = false,
    /** After `destroy()`, it still runs for this many `isAlive()` calls, like a process that takes a moment to end. */
    private val endsAfterChecks: Int = 0,
) : ProcessHandle {
    @Volatile
    private var alive = true

    @Volatile
    private var checksLeft = 0

    override fun pid(): Long = pid

    override fun parent(): Optional<ProcessHandle> = Optional.empty()

    override fun children(): Stream<ProcessHandle> = children.stream().map { it }

    override fun descendants(): Stream<ProcessHandle> {
        val all = mutableListOf<ProcessHandle>()
        var level: List<FakeHandle> = children
        while (level.isNotEmpty()) {
            all += level
            level = level.flatMap { it.children }
        }
        return all.stream()
    }

    override fun info(): ProcessHandle.Info =
        object : ProcessHandle.Info {
            override fun command(): Optional<String> = Optional.of(command)

            override fun commandLine(): Optional<String> = Optional.empty()

            override fun arguments(): Optional<Array<String>> = Optional.empty()

            override fun startInstant(): Optional<Instant> = Optional.ofNullable(start)

            override fun totalCpuDuration(): Optional<Duration> = Optional.empty()

            override fun user(): Optional<String> = Optional.empty()
        }

    override fun onExit(): CompletableFuture<ProcessHandle> = CompletableFuture()

    override fun supportsNormalTermination(): Boolean = true

    override fun destroy(): Boolean {
        calls += "destroy $pid"
        if (ignoresTerm) return true
        if (endsAfterChecks == 0) alive = false else checksLeft = endsAfterChecks
        return true
    }

    override fun destroyForcibly(): Boolean {
        calls += "destroyForcibly $pid"
        // Like the JDK's: false for a process that has ended already.
        if (refusesKill || !isAlive) return false
        alive = false
        return true
    }

    override fun isAlive(): Boolean {
        if (checksLeft > 0 && --checksLeft == 0) alive = false
        return alive && waitsFor?.isAlive != false
    }

    override fun compareTo(other: ProcessHandle): Int = pid.compareTo(other.pid())
}
