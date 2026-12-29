package dev.sluide.ide.mcp

import dev.sluide.backgroundtasks.NamedThreads
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val log = System.getLogger(OsNotifications::class.java.name)

/**
 * The command that shows [title] and [message] as an operating system notification on [osName], or `null` where there
 * is none. The texts are arguments of their own, never part of a script or a shell command. macOS: the title comes
 * first, as `osascript` reads options until its first argument that is none, which the app's title is (it must not
 * start with `-`). Linux: `notify-send` reads markup in the body, not in the summary, and unescapes backslashes in the
 * body (`\074` would be a `<` again).
 */
internal fun notificationCommand(
    osName: String,
    title: String,
    message: String,
): List<String>? =
    when {
        osName.startsWith("Mac") -> {
            require(!title.startsWith("-")) { "osascript would read the title as an option" }
            listOf(
                "osascript",
                "-e",
                "on run argv",
                "-e",
                "display notification (item 2 of argv) with title (item 1 of argv)",
                "-e",
                "end run",
                title,
                message,
            )
        }

        osName.startsWith("Linux") -> {
            listOf("notify-send", "--app-name=Thoreau", "--", title, escapeMarkup(message.escapeBody()))
        }

        else -> {
            null
        }
    }

private fun String.escapeBody(): String = replace("\\", "\\\\")

private fun escapeMarkup(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** [notificationCommand] for the operating system the app runs on. */
internal fun systemNotificationCommand(
    title: String,
    message: String,
): List<String>? = notificationCommand(System.getProperty("os.name"), title, message)

/**
 * Shows operating system notifications, off the calling thread. A tool that does not end within [timeout] is killed; a
 * missing one is logged once.
 */
internal class OsNotifications(
    private val command: (String, String) -> List<String>? = ::systemNotificationCommand,
    private val timeout: Duration = 5.seconds,
    private val executor: Executor = NamedThreads.single("Thoreau MCP notifications"),
    private val warn: (String) -> Unit = { log.log(System.Logger.Level.WARNING, it) },
) {
    private val warned = AtomicBoolean()

    fun send(
        title: String,
        message: String,
    ) {
        val call = command(title, message) ?: return
        executor.execute { run(call) }
    }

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
