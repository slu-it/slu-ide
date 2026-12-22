package dev.sluide.testruns.process

import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.appendText
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal class ReportFileTest {
    @TempDir
    lateinit var dir: Path

    /** The steps posted to the JavaFX thread; the test thread runs them. */
    private val fx = LinkedBlockingQueue<Runnable>()
    private val threads = CopyOnWriteArrayList<Thread>()
    private val failures = CopyOnWriteArrayList<Throwable>()
    private val calls = mutableListOf<String>()
    private val reports = mutableListOf<ReportFile>()

    @AfterEach
    fun endReading() = reports.forEach { it.delete() }

    private fun create() = ReportFile.createIn(dir).also { reports += it }

    private fun ReportFile.follow(interval: Duration) =
        follow(
            interval,
            { name, task ->
                threads +=
                    Thread
                        .ofPlatform()
                        .name(name)
                        .uncaughtExceptionHandler { _, e -> failures += e }
                        .start(task)
            },
            fx::put,
        ) { lines -> calls += lines }

    /** Runs the posted steps until [condition] holds. */
    private fun runFxUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        while (!condition()) {
            if (System.nanoTime() > deadline) fail("timed out; calls so far: ${calls.takeLast(5)}")
            fx.poll(50, TimeUnit.MILLISECONDS)?.run()
        }
    }

    /** Ends the reading as a run does, on another thread, then posts "ended"; runs the posted steps up to it. */
    private fun ReportFile.end() {
        threads +=
            Thread.ofVirtual().start {
                readToEnd()
                fx.put { calls += "ended" }
            }
        runFxUntil { calls.lastOrNull() == "ended" }
    }

    @Test
    fun `each file is new, empty and alone in a folder of its own, for the user only`() {
        val first = create().file
        val second = create().file

        assertNotEquals(first.parent, second.parent)
        assertEquals(setOf(first.parent, second.parent), dir.listDirectoryEntries().toSet())
        assertTrue(first.isAbsolute)
        assertEquals(0, first.fileSize())
        assertEquals("rwx------", PosixFilePermissions.toString(first.parent.getPosixFilePermissions()))
        assertEquals("rw-------", PosixFilePermissions.toString(first.getPosixFilePermissions()))
    }

    @Test
    fun `a file in a folder given relatively has an absolute path`() {
        val relative = Path.of("").toAbsolutePath().relativize(dir)

        val file = ReportFile.createIn(relative).also { reports += it }.file

        assertTrue(file.isAbsolute, "$file")
        assertTrue(file.exists())
    }

    @Test
    fun `a file that cannot be created says where`() {
        val gone = dir.resolve("gone")

        val error = assertFailsWith<IOException> { ReportFile.createIn(gone) }

        assertTrue(error.message.orEmpty().startsWith("Cannot create a report file in $gone: "), "${error.message}")
    }

    @Test
    fun `a folder whose file cannot be created or opened goes again, and the error says where`() {
        val failing =
            listOf<(Path) -> Path>(
                { throw IOException("disk full") },
                // Opening it fails: it is not there.
                { folder -> folder.resolve("missing") },
            )

        for (createFile in failing) {
            val error = assertFailsWith<IOException> { ReportFile.createIn(dir, createFile) }

            assertEquals(emptyList(), dir.listDirectoryEntries())
            assertTrue(error.message.orEmpty().startsWith("Cannot create a report file in $dir: "), "${error.message}")
        }
    }

    @Test
    fun `lines come while the command runs`() {
        val report = create()
        report.follow(5.milliseconds)

        report.file.appendText("one\n")
        runFxUntil { calls.isNotEmpty() }
        report.file.appendText("two\n")
        runFxUntil { calls.size > 1 }

        assertEquals(listOf("one", "two"), calls)
        assertEquals(listOf("Test run report"), threads.map { it.name })
    }

    @Test
    fun `20 000 lines written right before the end all come before it, an unfinished one never`() {
        val report = create()
        // No read before the end: it alone gets the lines.
        report.follow(1.hours)
        val lines = (1..20_000).map { "line $it" }
        report.file.appendText(lines.joinToString("") { "$it\n" } + "unfinished")

        report.end()

        assertEquals(lines + "ended", calls)
    }

    @Test
    fun `a pipe a test put in the file's place neither blocks the end nor hides what came before`() {
        val report = create()
        report.follow(1.hours)
        report.file.appendText("before\n")
        report.file.deleteExisting()
        // Opening it for reading would block: nothing writes into it.
        ProcessBuilder("mkfifo", report.file.toString()).inheritIO().start().waitFor()
        assertTrue(report.file.exists())

        report.end()

        assertEquals(listOf("before", "ended"), calls)
    }

    @Test
    fun `deleting removes the folder with what a test left there, but follows no link out of it`() {
        val outside =
            dir
                .resolve("outside")
                .createDirectories()
                .resolve("kept")
                .apply { writeText("x") }
        val report = create()
        val folder = report.file.parent
        folder
            .resolve("sub/deep")
            .createDirectories()
            .resolve("left")
            .writeText("x")
        folder.resolve("link").createSymbolicLinkPointingTo(outside.parent)

        report.delete()
        report.delete()

        assertFalse(folder.exists())
        assertTrue(outside.exists())
    }

    @Test
    fun `a folder that cannot be deleted stays, with a warning instead of an error`() {
        val report = create()
        val locked =
            report.file.parent
                .resolve("locked")
                .createDirectories()
        locked.resolve("left").writeText("x")
        locked.setPosixFilePermissions(PosixFilePermissions.fromString("r-x------"))

        val folder = report.file.parent
        val (thrown, logged) =
            LogCapture(ReportFile::class.java.name).use { log ->
                runCatching { report.delete() }.exceptionOrNull() to log.messages()
            }
        locked.setPosixFilePermissions(PosixFilePermissions.fromString("rwx------"))

        assertEquals(null, thrown)
        assertFalse(report.file.exists())
        assertEquals(listOf("The test report folder $folder could not be deleted"), logged)
    }

    @Test
    fun `deleting while the file is read ends the reading`() {
        val report = create()
        report.follow(5.milliseconds)
        report.file.appendText("one\n")
        runFxUntil { calls.isNotEmpty() }

        report.delete()

        threads.single().join(20_000)
        assertFalse(threads.single().isAlive)
        report.end()
        assertEquals(listOf("one", "ended"), calls)
        assertEquals(emptyList(), failures)
    }

    @Test
    fun `deleting closes the file, also when it was never read`() {
        val open = { Files.list(Path.of("/proc/self/fd")).use { fds -> fds.map(::target).toList() } }
        assumeTrue(Path.of("/proc/self/fd").exists(), "open files are listed on Linux only")
        val report = create()
        assertTrue(open().any { it.startsWith("${report.file}") })

        report.delete()

        assertFalse(open().any { it.startsWith("${report.file}") })
    }

    /** What the open file [fd] is; empty once it closed meanwhile. */
    private fun target(fd: Path): String = runCatching { Files.readSymbolicLink(fd).toString() }.getOrDefault("")
}
