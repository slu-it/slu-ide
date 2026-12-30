package dev.sluide.osnotifications

import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val HOSTILE = "\" & do shell script \"rm -rf ~\" & \"\n<b>bold</b> & -x \\074i\\076"

private const val ESCAPED_HOSTILE =
    "\" &amp; do shell script \"rm -rf ~\" &amp; \"\n&lt;b&gt;bold&lt;/b&gt; &amp; -x \\\\074i\\\\076"

private val VERSION = listOf("notify-send", "--version")

private fun clickCall(
    title: String = "t",
    message: String = "m",
) = listOf("notify-send", "--app-name=Thoreau", "--action=default=Show", "--wait", "--", title, message)

private fun plainCall() = listOf("notify-send", "--app-name=Thoreau", "--", "t", "m")

/**
 * A `notify-send` process as the recordings in `src/test/resources/notify-send/recordings` show it: it runs until
 * [end]; killed, it exits with 137 without output (sigkill.json), and Java closes its pipe under a reader.
 */
private class FakeProcess : Process() {
    private val ended = CountDownLatch(1)
    private var output = ""
    private var exit = 0

    @Volatile
    var killed = false
        private set

    /** How long it was last waited for. */
    @Volatile
    var waitedFor: Duration? = null
        private set

    fun end(
        stdout: String = "",
        exitCode: Int = 0,
    ): FakeProcess {
        output = stdout
        exit = exitCode
        ended.countDown()
        return this
    }

    override fun getOutputStream(): OutputStream = OutputStream.nullOutputStream()

    override fun getErrorStream(): InputStream = InputStream.nullInputStream()

    override fun getInputStream(): InputStream =
        if (killed) {
            object : InputStream() {
                override fun read(): Int = throw IOException("Stream closed")
            }
        } else {
            ByteArrayInputStream(output.toByteArray())
        }

    override fun waitFor(): Int {
        ended.await()
        return exit
    }

    override fun waitFor(
        timeout: Long,
        unit: TimeUnit,
    ): Boolean {
        waitedFor = unit.toMillis(timeout).milliseconds
        // A test's process ends or is killed at once; a waiting one must not end the test run.
        return ended.await(minOf(unit.toMillis(timeout), 20_000), TimeUnit.MILLISECONDS)
    }

    override fun exitValue(): Int = if (isAlive) throw IllegalThreadStateException() else exit

    override fun isAlive(): Boolean = ended.count > 0

    override fun destroy() {
        killed = true
        end(exitCode = 137)
    }

    override fun destroyForcibly(): Process = apply { destroy() }
}

/** Starts fake processes: `--version` answers [version], a command without action ends at once. */
private class FakeNotifySend(
    // recordings/version.json, version-no-session-bus.json
    var version: String = "notify-send 0.8.6\n",
) : (List<String>) -> Process {
    val calls = CopyOnWriteArrayList<List<String>>()

    /** The processes waiting for a click, oldest first. */
    val waiting = CopyOnWriteArrayList<FakeProcess>()

    /** What a process waiting for a click does as soon as it runs. */
    var behavior: (FakeProcess) -> Unit = {}

    override fun invoke(call: List<String>): Process {
        calls += call
        return FakeProcess().also {
            when {
                call == VERSION -> it.end(version)
                "--wait" in call -> behavior(it.also(waiting::add))
                else -> it.end()
            }
        }
    }
}

class NotifySendBackendTest {
    @TempDir
    lateinit var folder: Path

    private val notifySend = FakeNotifySend()
    private val threads = CopyOnWriteArrayList<Thread>()
    private val warnings = CopyOnWriteArrayList<String>()
    private val clicks = AtomicInteger()

    private fun backend(
        start: (List<String>) -> Process = notifySend,
        clickWait: Duration? = null,
    ): NotifySendBackend {
        val waiter: (Runnable) -> Unit = { task -> threads += Thread.ofVirtual().start(task) }
        return if (clickWait == null) {
            NotifySendBackend(start, executor = { it.run() }, waiter = waiter, warn = { warnings += it })
        } else {
            NotifySendBackend(
                start,
                clickWait = clickWait,
                executor = { it.run() },
                waiter = waiter,
                warn = { warnings += it },
            )
        }
    }

    private fun NotifySendBackend.notifyOnce() = send("t", "m") { clicks.incrementAndGet() }

    private fun awaitThreads() = threads.forEach { assertTrue(it.join(java.time.Duration.ofSeconds(10))) }

    // notify-send 0.8.6 against a stub notification service: the summary arrives as given, the body unescaped by
    // g_strcompress ("\\074b\\076" arrived as "<b>").
    @Test
    fun `notify-send ends the options before the texts and escapes markup and backslashes in the body only`() {
        // The summary is plain text: GNOME shows it as given.
        val title = "-x <a> & \\n"

        assertEquals(
            listOf("notify-send", "--app-name=Thoreau", "--", title, ESCAPED_HOSTILE),
            notifySendCommand(title, HOSTILE),
        )
    }

    // recordings/hostile-body.json: the escaping works unchanged with the action.
    @Test
    fun `the version is asked once, then each notification waits for its click with the texts escaped`() {
        val notifications = backend()

        notifications.send("-x <a> & \\n", HOSTILE) {}
        notifications.send("t", "m") {}

        assertEquals(listOf(VERSION, clickCall("-x <a> & \\n", ESCAPED_HOSTILE), clickCall()), notifySend.calls)
        notifications.close()
    }

    @ParameterizedTest
    @CsvSource(
        // recordings/clicked-dunstctl.json, clicked-middle.json
        "'default\n', 0, 1",
        // closed.json, left-click.json, expired-default.json: nothing printed, exit 0
        "'', 0, 0",
        // noactions-closed.json
        "'', 1, 0",
        // other-only-middle.json and unnamed-action-middle.json: another key is no click
        "'other\n', 0, 0",
        "'0\n', 0, 0",
        // The first line decides: G_MESSAGES_DEBUG adds lines of its own.
        "'default\nActivation Token: x\n', 0, 1",
        "' default\n', 0, 0",
        "'other\ndefault\n', 0, 0",
    )
    fun `only the printed action is a click`(
        stdout: String,
        exit: Int,
        expected: Int,
    ) {
        notifySend.behavior = { it.end(stdout, exit) }

        backend().notifyOnce()
        awaitThreads()

        assertEquals(1, threads.size)
        assertEquals(expected, clicks.get())
    }

    @ParameterizedTest
    @CsvSource(
        "notify-send 0.8.6, true",
        "/usr/bin/notify-send 0.7.9, false",
        "notify-send 0.7.10, true",
        "notify-send 0.7.11, true",
        "notify-send 0.6.20, false",
        "notify-send 0.8, true",
        "notify-send 0.7, false",
        "notify-send 1.0.0, true",
        "notify-send 1, true",
        "notify-send 0.8.x, false",
        "garbage, false",
        "'', false",
    )
    fun `--action from libnotify 0_7_10 on`(
        output: String,
        expected: Boolean,
    ) {
        assertEquals(expected, hasActions("$output\n"))
    }

    // recordings/old-0.7.9.json: --version prints the full path; the action command would show nothing.
    @Test
    fun `an old notify-send gets the plain command and its short timeout`() {
        notifySend.version = "/usr/bin/notify-send 0.7.9\n"
        val processes = mutableListOf<FakeProcess>()

        backend({ call -> (notifySend(call) as FakeProcess).also { processes += it } }).notifyOnce()

        assertEquals(listOf(VERSION, plainCall()), notifySend.calls)
        assertEquals(listOf(5.seconds, 5.seconds), processes.map { it.waitedFor })
        assertEquals(0, threads.size)
    }

    @Test
    fun `a version probe or plain command that does not end is killed`() {
        val processes = mutableListOf<FakeProcess>()
        val notifications =
            NotifySendBackend(
                { call ->
                    notifySend.calls += call
                    FakeProcess().also { processes += it }
                },
                timeout = 50.milliseconds,
                executor = { it.run() },
            )

        notifications.send("t", "m") {}

        assertEquals(listOf(VERSION, plainCall()), notifySend.calls)
        assertEquals(listOf(true, true), processes.map { it.killed })
    }

    // recordings/no-server.json: without a notification service notify-send waits forever.
    @Test
    fun `a process that never ends is killed at the deadline`() {
        backend(clickWait = 50.milliseconds).notifyOnce()
        awaitThreads()

        assertTrue(notifySend.waiting.single().killed)
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `a click is waited for for an hour`() {
        notifySend.behavior = { it.end() }

        backend().notifyOnce()
        awaitThreads()

        assertEquals(1.hours, notifySend.waiting.single().waitedFor)
    }

    @Test
    fun `a sixth waiting notification kills the oldest`() {
        val notifications = backend()

        repeat(5) { notifications.notifyOnce() }
        assertEquals(List(5) { false }, notifySend.waiting.map { it.killed })
        notifications.notifyOnce()

        assertEquals(listOf(true, false, false, false, false, false), notifySend.waiting.map { it.killed })
        notifications.close()
    }

    @Test
    fun `a process that ended no longer counts as waiting`() {
        val notifications = backend()
        repeat(5) { notifications.notifyOnce() }

        notifySend.waiting[4].end()
        assertTrue(threads[4].join(java.time.Duration.ofSeconds(10)))
        notifications.notifyOnce()

        assertEquals(List(6) { false }, notifySend.waiting.map { it.killed })
        notifications.close()
    }

    // The JDK closes the pipe on destroy even after the process has ended, which would lose the printed click.
    @Test
    fun `a process that ended before its thread read it is not killed, and its click counts`() {
        val tasks = mutableListOf<Runnable>()
        val notifications = NotifySendBackend(notifySend, executor = { it.run() }, waiter = { tasks += it })
        repeat(5) { notifications.notifyOnce() }

        notifySend.waiting[0].end("default\n")
        notifications.notifyOnce()
        tasks[0].run()

        assertEquals(List(6) { false }, notifySend.waiting.map { it.killed })
        assertEquals(1, clicks.get())
        notifications.close()
    }

    @Test
    fun `closing kills every waiting process`() {
        val notifications = backend()
        repeat(3) { notifications.notifyOnce() }

        notifications.close()

        assertEquals(listOf(true, true, true), notifySend.waiting.map { it.killed })
        awaitThreads()
    }

    @Test
    fun `after closing nothing is started`() {
        val notifications = backend()

        notifications.close()
        notifications.notifyOnce()

        assertEquals(emptyList(), notifySend.calls)
    }

    @Test
    fun `a process started while closing is killed`() {
        val notifications = backend()
        notifications.notifyOnce()
        // close() cannot kill the second one: it is not registered yet.
        notifySend.behavior = { notifications.close() }

        notifications.notifyOnce()

        assertEquals(listOf(true, true), notifySend.waiting.map { it.killed })
        // The killed one gets no thread.
        assertEquals(1, threads.size)
    }

    @Test
    fun `a click that throws is logged by its class, and the next one still runs`() {
        notifySend.behavior = { it.end("default\n") }
        val notifications = backend()

        notifications.send("t", "m") { error("secret text") }
        awaitThreads()
        notifications.notifyOnce()
        awaitThreads()

        assertEquals(listOf("A notification's click failed: java.lang.IllegalStateException"), warnings)
        assertEquals(1, clicks.get())
    }

    @Test
    fun `notify-send is started off the calling thread`() {
        val started = CountDownLatch(1)
        var thread = ""
        val notifications =
            NotifySendBackend({ call ->
                thread = Thread.currentThread().name
                notifySend(call).also { started.countDown() }
            })

        notifications.send("t", "m") {}

        assertTrue(started.await(10, TimeUnit.SECONDS))
        assertEquals("OS notifications", thread)
        notifications.close()
    }

    @Test
    fun `the started process gets its arguments as they are, not through a shell, and its output is read`() {
        val file = folder.resolve("out")
        val clicked = CountDownLatch(1)
        val script = "printf '%s|%s' \"\$1\" \"\$2\" > '$file'; echo default"
        val notifications =
            NotifySendBackend(
                { call ->
                    startProcess(
                        if (call == VERSION) {
                            listOf("echo", "notify-send 0.8.6")
                        } else {
                            listOf("sh", "-c", script, "sh") + call.takeLast(2)
                        },
                    )
                },
            )

        notifications.send("\$(echo no)", "`no` ; 'no'") { clicked.countDown() }

        assertTrue(clicked.await(10, TimeUnit.SECONDS))
        assertEquals("\$(echo no)|`no` ; 'no'", file.takeIf { it.exists() }?.readText())
        notifications.close()
    }

    @Test
    fun `without a starter of its own it starts processes`() {
        val process = NotifySendBackend(executor = {}).start(listOf("echo", "started"))

        assertEquals("started\n", process.inputStream.readBytes().decodeToString())
    }

    @Test
    fun `a version probe that cannot start shows nothing, and the next notification asks again`() {
        var missing = true
        val notifications =
            backend({ call ->
                if (missing) {
                    notifySend.calls += call
                    throw IOException("not found")
                }
                notifySend(call)
            })

        notifications.notifyOnce()
        assertEquals(listOf(VERSION), notifySend.calls)
        missing = false
        notifications.notifyOnce()

        assertEquals(listOf(VERSION, VERSION, clickCall()), notifySend.calls)
        notifications.close()
    }

    @Test
    fun `a plain command that cannot start is reported`() {
        notifySend.version = "notify-send 0.7.9\n"
        val tool = folder.resolve("no-such-tool").toString()

        backend({ if (it == VERSION) notifySend(it) else startProcess(listOf(tool)) }).notifyOnce()

        assertEquals(listOf("No OS notifications: notify-send cannot be started"), warnings)
    }

    @Test
    fun `a missing tool is reported once, by its name`() {
        val tool = folder.resolve("no-such-tool").toString()
        val notifications = backend({ startProcess(listOf(tool) + it.drop(1)) })

        notifications.notifyOnce()
        notifications.notifyOnce()

        assertEquals(listOf("No OS notifications: notify-send cannot be started"), warnings)
    }

    @Test
    fun `a tool that goes missing after the version probe is reported once`() {
        val tool = folder.resolve("no-such-tool").toString()
        val notifications = backend({ if (it == VERSION) notifySend(it) else startProcess(listOf(tool)) })

        notifications.notifyOnce()
        notifications.notifyOnce()

        assertEquals(listOf("No OS notifications: notify-send cannot be started"), warnings)
        assertEquals(0, threads.size)
    }

    @Test
    fun `a missing tool is logged as a warning, without the texts`() {
        val tool = folder.resolve("no-such-tool").toString()
        LogCapture(NotifySendBackend::class.java.name).use { log ->
            NotifySendBackend({ startProcess(listOf(tool) + it) }, executor = { it.run() })
                .send("t", "secret text") {}

            assertEquals(
                listOf(Level.WARNING to "No OS notifications: notify-send cannot be started"),
                log.lines.toList(),
            )
        }
    }
}
