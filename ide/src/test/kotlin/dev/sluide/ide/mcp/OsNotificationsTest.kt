package dev.sluide.ide.mcp

import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.logging.Level
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val HOSTILE = "\" & do shell script \"rm -rf ~\" & \"\n<b>bold</b> & -x \\074i\\076"

class OsNotificationsTest {
    @TempDir
    lateinit var folder: Path

    @Test
    fun `macOS passes title and message as arguments of a fixed script, the title first`() {
        val command = notificationCommand("Mac OS X", "Thoreau: -x \"'", HOSTILE)

        assertEquals(
            listOf(
                "osascript",
                "-e",
                "on run argv",
                "-e",
                "display notification (item 2 of argv) with title (item 1 of argv)",
                "-e",
                "end run",
                "Thoreau: -x \"'",
                HOSTILE,
            ),
            command,
        )
    }

    // notify-send 0.8.6 against a stub notification service: the summary arrives as given, the body unescaped by
    // g_strcompress ("\\074b\\076" arrived as "<b>").
    @Test
    fun `Linux ends the options before the texts and escapes markup and backslashes in the body only`() {
        val command = notificationCommand("Linux", "-x <a> & \\n", HOSTILE)

        assertEquals(
            listOf(
                "notify-send",
                "--app-name=Thoreau",
                "--",
                // The summary is plain text: GNOME shows it as given.
                "-x <a> & \\n",
                "\" &amp; do shell script \"rm -rf ~\" &amp; \"\n&lt;b&gt;bold&lt;/b&gt; &amp; -x \\\\074i\\\\076",
            ),
            command,
        )
    }

    @Test
    fun `macOS refuses a title that osascript would read as an option`() {
        val refused = assertFailsWith<IllegalArgumentException> { notificationCommand("Mac OS X", "-e", "m") }

        assertEquals("osascript would read the title as an option", refused.message)
    }

    @Test
    fun `other systems get no notification`() {
        assertNull(notificationCommand("Windows 11", "t", "m"))
    }

    @Test
    fun `the running system's command is the one for its name`() {
        val expected = notificationCommand(System.getProperty("os.name"), "t", "m")

        assertEquals(expected, systemNotificationCommand("t", "m"))
    }

    @Test
    fun `without a command of its own it runs the system's`() {
        var runs = 0

        OsNotifications(executor = { runs++ }).send("t", "m")

        assertEquals(if (systemNotificationCommand("t", "m") == null) 0 else 1, runs)
    }

    @Test
    fun `a tool that needs a moment is waited for`() {
        val done = folder.resolve("done")
        val notifications =
            OsNotifications(command = { _, _ -> listOf("sh", "-c", "sleep 0.5; : > '$done'") }, executor = { it.run() })

        notifications.send("t", "m")

        assertTrue(done.exists())
    }

    @Test
    fun `a system without notifications runs nothing`() {
        var runs = 0
        val notifications = OsNotifications(command = { _, _ -> null }, executor = { runs++ })

        notifications.send("t", "m")

        assertEquals(0, runs)
    }

    @Test
    fun `the command is run with its arguments as they are, not by a shell`() {
        val file = folder.resolve("out")
        val notifications =
            OsNotifications(
                command = {
                    title,
                    message,
                    ->
                    listOf("sh", "-c", "printf '%s|%s' \"\$1\" \"\$2\" > '$file'", "sh", title, message)
                },
                executor = { it.run() },
            )

        notifications.send("\$(echo no)", "`no` ; 'no'")

        assertEquals("\$(echo no)|`no` ; 'no'", file.takeIf { it.exists() }?.readText())
    }

    @Test
    fun `a tool that does not end is killed after the timeout`() {
        val pid = folder.resolve("pid")
        val notifications =
            OsNotifications(
                command = { _, _ -> listOf("sh", "-c", "echo \$\$ > '$pid'; exec sleep 30") },
                timeout = 500.milliseconds,
                executor = { it.run() },
            )
        val started = System.nanoTime()

        notifications.send("t", "m")

        assertTrue((System.nanoTime() - started) / 1_000_000_000 < 10.seconds.inWholeSeconds)
        val process =
            ProcessHandle.of(
                pid
                    .takeIf { it.exists() }
                    ?.readText()
                    ?.trim()
                    ?.toLong() ?: -1,
            )
        assertTrue(pid.exists())
        // The kill takes a moment to arrive.
        process.ifPresent { it.onExit().get(5, java.util.concurrent.TimeUnit.SECONDS) }
        assertFalse(process.map { it.isAlive }.orElse(false))
    }

    @Test
    fun `a missing tool is reported once, by its name`() {
        val tool = folder.resolve("no-such-tool").toString()
        val warnings = mutableListOf<String>()
        val notifications =
            OsNotifications(command = { _, _ -> listOf(tool) }, executor = { it.run() }, warn = { warnings += it })

        notifications.send("t", "m")
        notifications.send("t", "m")

        assertEquals(listOf("No OS notifications: $tool cannot be started"), warnings)
    }

    @Test
    fun `a missing tool is logged as a warning, without the texts`() {
        val tool = folder.resolve("no-such-tool").toString()
        LogCapture(OsNotifications::class.java.name).use { log ->
            OsNotifications(command = { _, message -> listOf(tool, message) }, executor = { it.run() })
                .send("t", "secret text")

            assertEquals(listOf(Level.WARNING to "No OS notifications: $tool cannot be started"), log.lines.toList())
        }
    }
}
