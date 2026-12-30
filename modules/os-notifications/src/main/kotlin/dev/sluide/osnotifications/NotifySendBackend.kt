package dev.sluide.osnotifications

import dev.sluide.backgroundtasks.NamedThreads
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

private val log = System.getLogger(NotifySendBackend::class.java.name)

private const val TOOL = "notify-send"

/** Enough for the first line, `default`; what follows it does not count. */
private const val CLICK_BYTES = 16

/** Enough for `--version`, which prints the tool's path on old builds. */
private const val VERSION_BYTES = 4096

/** The first libnotify whose `notify-send` knows `--action` and `--wait`. */
private val FIRST_WITH_ACTIONS = listOf(0, 7, 10)

/**
 * The `notify-send` command that shows [title] and [message]. The texts are arguments of their own, never part of a
 * script or a shell command. `notify-send` reads markup in the body, not in the summary, and unescapes backslashes in
 * the body (`\074` would be a `<` again).
 */
internal fun notifySendCommand(
    title: String,
    message: String,
): List<String> = command(emptyList(), title, message)

/**
 * As [notifySendCommand], but `notify-send` then runs until the notification is gone and prints `default` if the user
 * clicked it. No `-t`: it would lose the clicks on a notification the server keeps longer.
 */
internal fun notifySendClickCommand(
    title: String,
    message: String,
): List<String> = command(listOf("--action=default=Show", "--wait"), title, message)

private fun command(
    options: List<String>,
    title: String,
    message: String,
): List<String> = listOf(TOOL, "--app-name=Thoreau") + options + listOf("--", title, escapeMarkup(message.escapeBody()))

private fun String.escapeBody(): String = replace("\\", "\\\\")

private fun escapeMarkup(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** Whether the `notify-send` that printed [versionOutput] (`notify-send 0.8.6`) knows `--action`. */
internal fun hasActions(versionOutput: String): Boolean {
    val version =
        versionOutput
            .trim()
            .substringAfterLast(' ')
            .split('.')
            .map { it.toIntOrNull() ?: return false }
    val difference = FIRST_WITH_ACTIONS.indices.map { version.getOrElse(it) { 0 }.compareTo(FIRST_WITH_ACTIONS[it]) }
    return (difference.firstOrNull { it != 0 } ?: 0) >= 0
}

internal fun startProcess(call: List<String>): Process =
    ProcessBuilder(call).redirectError(ProcessBuilder.Redirect.DISCARD).start()

/**
 * Shows notifications through `notify-send` (Linux), off the calling thread. From libnotify 0.7.10 on, each
 * notification has a process of its own that waits for the click, on a thread of its own, for at most [clickWait]; at
 * most [maxWaiting] wait, the oldest is killed for a newer one, and [close] kills them all. A killed one leaves its
 * notification on screen. An older `notify-send` shows the notification without a click. The version probe and the
 * plain command are killed after [timeout]; a missing tool is logged once.
 */
internal class NotifySendBackend(
    internal val start: (List<String>) -> Process = ::startProcess,
    private val timeout: Duration = 5.seconds,
    private val clickWait: Duration = 1.hours,
    private val maxWaiting: Int = 5,
    private val executor: Executor = NamedThreads.single("OS notifications"),
    private val waiter: (Runnable) -> Unit = { NamedThreads.virtual("OS notification click", it) },
    private val warn: (String) -> Unit = { log.log(System.Logger.Level.WARNING, it) },
) : NotificationBackend {
    private val warned = AtomicBoolean()

    /** Whether the tool knows `--action`, asked once; only the [executor]'s thread reads and writes it. */
    private var actions: Boolean? = null

    private val lock = Any()

    /** The processes waiting for a click, oldest first. */
    private val waiting = ArrayDeque<Process>()

    private var closed = false

    override fun send(
        title: String,
        message: String,
        onClick: () -> Unit,
    ) = executor.execute { show(title, message, onClick) }

    override fun close() {
        val left =
            synchronized(lock) {
                closed = true
                waiting.toList()
            }
        left.forEach { it.destroyForcibly() }
    }

    private fun show(
        title: String,
        message: String,
        onClick: () -> Unit,
    ) {
        if (synchronized(lock) { closed }) return
        val clickable = actions ?: probe() ?: return
        if (!clickable) {
            launch(notifySendCommand(title, message))?.endsWithin(timeout)
            return
        }
        val process = launch(notifySendClickCommand(title, message)) ?: return
        synchronized(lock) {
            // Closed while it was starting.
            if (closed) {
                process.destroyForcibly()
                return
            }
            // An ended one is left alone: the JDK closes its pipe on destroy, which would lose a printed click.
            waiting.removeIf { !it.isAlive }
            waiting.addLast(process)
            if (waiting.size > maxWaiting) waiting.removeFirst().destroyForcibly()
        }
        waiter { awaitClick(process, onClick) }
    }

    /** Null when the tool cannot be started. */
    private fun probe(): Boolean? {
        val process = launch(listOf(TOOL, "--version")) ?: return null
        process.endsWithin(timeout)
        return hasActions(process.printed(VERSION_BYTES)).also { actions = it }
    }

    private fun launch(call: List<String>): Process? =
        try {
            start(call)
        } catch (_: IOException) {
            // Not the exception's message: it quotes the command, with the agent's text.
            if (warned.compareAndSet(false, true)) warn("No OS notifications: $TOOL cannot be started")
            null
        }

    private fun awaitClick(
        process: Process,
        onClick: () -> Unit,
    ) {
        process.endsWithin(clickWait)
        // Only the printed action is a click: a close and an expiry end with 0 too.
        if (process.printed(CLICK_BYTES).lineSequence().first() != "default") return
        try {
            onClick()
        } catch (e: Exception) {
            // Not the message: it may quote the notification's texts.
            warn("A notification's click failed: ${e.javaClass.name}")
        }
    }
}

/** Waits for the end, killing the process after [limit]. */
private fun Process.endsWithin(limit: Duration) {
    if (!waitFor(limit.inWholeMilliseconds, TimeUnit.MILLISECONDS)) destroyForcibly()
}

/** The start of the output of an ended process; empty once killing it has closed the pipe. */
private fun Process.printed(limit: Int): String =
    try {
        String(inputStream.readNBytes(limit))
    } catch (_: IOException) {
        ""
    }
