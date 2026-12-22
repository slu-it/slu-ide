package dev.sluide.pythontests.run

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission.OWNER_READ
import java.nio.file.attribute.PosixFilePermission.OWNER_WRITE
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

internal class RunnerScriptTest {
    @TempDir
    lateinit var cache: Path

    private val resource = checkNotNull(RunnerScript::class.java.getResource("runner.py")) { "no runner" }.readBytes()

    @Test
    fun `writes the resource into a folder named by its content, readable by the user only`() {
        val file = RunnerScript(cache).file()

        assertEquals("runner.py", file.fileName.toString())
        assertEquals(cache, file.parent.parent)
        assertTrue(
            file.parent.fileName
                .toString()
                .matches(Regex("[0-9a-f]{64}")),
        )
        assertContentEquals(resource, file.readBytes())
        assertEquals(listOf(file), file.parent.listDirectoryEntries())
        assumeTrue("posix" in FileSystems.getDefault().supportedFileAttributeViews())
        assertEquals(setOf(OWNER_READ, OWNER_WRITE), Files.getPosixFilePermissions(file))
    }

    /** Without a real pytest too, a name changed on one side only fails. */
    @Test
    fun `the runner reads the report variable and the rerun argument by the names Thoreau gives them`() {
        fun assigned(name: String) = Regex("""(?m)^$name = "([^"]*)"$""").find(String(resource))?.groupValues?.get(1)

        assertEquals(REPORT_VARIABLE, assigned("REPORT_VARIABLE"))
        assertEquals(RERUN_ARGUMENT, assigned("RERUN"))
    }

    @Test
    fun `reuses a file that holds the resource`() {
        val file = RunnerScript(cache).file()
        assertContentEquals(resource, file.readBytes())
        val before = Files.readAttributes(file, "unix:ino")["ino"]

        assertEquals(file, RunnerScript(cache).file())

        assertEquals(before, Files.readAttributes(file, "unix:ino")["ino"])
    }

    @Test
    fun `repairs a changed file, also one of the same size`() {
        val file = RunnerScript(cache).file()
        file.writeText("x".repeat(resource.size))

        RunnerScript(cache).file()
        assertContentEquals(resource, file.readBytes())

        file.writeText("short")
        RunnerScript(cache).file()
        assertContentEquals(resource, file.readBytes())
    }

    @Test
    fun `two windows at once both get the whole file`() {
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(8)
        try {
            val results =
                List(32) {
                    executor.submit<Pair<Path, String>> {
                        start.await()
                        val file = RunnerScript(cache).file()
                        file to file.readText()
                    }
                }
            start.countDown()

            val files = results.map { it.get(30, TimeUnit.SECONDS) }

            assertEquals(1, files.map { it.first }.distinct().size)
            assertTrue(files.all { it.second == String(resource) })
            assertEquals(
                1,
                files
                    .first()
                    .first.parent
                    .listDirectoryEntries()
                    .size,
            )
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `a move that fails leaves no temp file behind`() {
        val file = RunnerScript(cache).file()
        Files.delete(file)
        Files.createDirectories(file.resolve("in the way"))

        assertFailsWith<IOException> { RunnerScript(cache).file() }

        assertEquals(listOf(file), file.parent.listDirectoryEntries())
    }

    @Test
    fun `a folder that cannot be written is an IOException`() {
        assumeTrue("posix" in FileSystems.getDefault().supportedFileAttributeViews())
        Files.setPosixFilePermissions(cache, PosixFilePermissions.fromString("r-x------"))
        try {
            assumeTrue(!Files.isWritable(cache), "running as root")

            assertFailsWith<IOException> { RunnerScript(cache).file() }
        } finally {
            Files.setPosixFilePermissions(cache, PosixFilePermissions.fromString("rwx------"))
        }
    }
}
