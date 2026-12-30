package dev.sluide.osnotifications

import dev.sluide.backgroundtasks.NamedThreads
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val log = System.getLogger(NotifySendBackend::class.java.name)

/**
 * The `notify-send` command that shows [title] and [message]. The texts are arguments of their own, never part of a
 * script or a shell command. `notify-send` reads markup in the body, not in the summary, and unescapes backslashes in
 * the body (`\074` would be a `<` again).
 */
internal fun notifySendCommand(
    title: String,
    message: String,
): List<String> = listOf("notify-send", "--app-name=Thoreau", "--", title, escapeMarkup(message.escapeBody()))

private fun String.escapeBody(): String = replace("\\", "\\\\")

private fun escapeMarkup(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/**
 * Shows notifications through `notify-send` (Linux), off the calling thread. A tool that does not end within [timeout]
 * is killed; a missing one is logged once. A click does nothing yet.
 */
internal class NotifySendBackend(
    internal val command: (String, String) -> List<String> = ::notifySendCommand,
    private val timeout: Duration = 5.seconds,
    private val executor: Executor = NamedThreads.single("OS notifications"),
    private val warn: (String) -> Unit = { log.log(System.Logger.Level.WARNING, it) },
) : NotificationBackend {
    private val warned = AtomicBoolean()

    override fun send(
        title: String,
        message: String,
        onClick: () -> Unit,
    ) {
        val call = command(title, message)
        executor.execute { run(call) }
    }

    override fun close() = Unit

    private fun run(call: List<String>) {
        val process =
            try {
                ProcessBuilder(call)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            } catch (_: IOException) {
                // Not the exception's message: it quotes the command, with the agent's text.
                if (warned.compareAndSet(false, true)) warn("No OS notifications: ${call.first()} cannot be started")
                return
            }
        if (!process.waitFor(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)) process.destroyForcibly()
    }
}
