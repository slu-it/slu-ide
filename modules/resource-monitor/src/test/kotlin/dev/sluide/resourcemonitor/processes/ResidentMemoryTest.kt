package dev.sluide.resourcemonitor.processes

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResidentMemoryTest {
    private fun recordedStatus(): String =
        // Recorded in the Linux sandbox with `cat /proc/self/status` (VmRSS: 1312 kB).
        checkNotNull(javaClass.getResource("proc-self-status.txt")).readText()

    @Test
    fun `the VmRSS line of a proc status gives the bytes, a zombie's status without one nothing`() {
        val zombie =
            recordedStatus()
                .lines()
                .filterNot {
                    it.startsWith(
                        "Vm",
                    ) || it.startsWith("Rss")
                }.joinToString("\n")

        assertEquals(1312L * 1024, parseVmRss(recordedStatus()))
        assertNull(parseVmRss(zombie))
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = ["VmRSS:\t    2048 kB|2097152", "VmRSS:\t   many kB|", "VmRSS:\t 12 MB|", "VmRSS:|", "VmRSSx:\t 2 kB|"],
    )
    fun `only a VmRSS line with a number of kB gives bytes`(
        line: String,
        bytes: Long?,
    ) {
        assertEquals(bytes, parseVmRss("Name:\tx\n$line\nThreads:\t1\n"))
    }

    @Test
    fun `proc status memory reads each pid's status and leaves out those without one`(
        @TempDir proc: Path,
    ) {
        proc
            .resolve("7")
            .createDirectories()
            .resolve("status")
            .writeText(recordedStatus())
        proc
            .resolve("8")
            .createDirectories()
            .resolve("status")
            .writeText("Name:\tz\nState:\tZ (zombie)\n")

        assertEquals(mapOf(7L to 1312L * 1024), ProcStatusMemory(proc).of(listOf(7, 8, 9)))
    }

    @Test
    fun `proc status memory reads the real proc of this JVM on Linux`() {
        assumeTrue(System.getProperty("os.name").startsWith("Linux"))
        val self = ProcessHandle.current().pid()

        val rss = ProcStatusMemory().of(listOf(self))[self]

        assertTrue(rss != null && rss > 1024 * 1024, "a JVM holds more than a MiB, was $rss")
    }

    @Test
    fun `ps output gives the bytes per pid, skipping what is not two numbers`() {
        // The documented ps(1) output format of `-o pid=,rss=`: right-aligned columns, RSS in KiB, no line for a pid
        // that ended; checked on macOS in the follow-up list.
        val output = "    1  1664\n  123 45678\n\n  oops\n 99 12 extra\n x5 12\n 77 y\n4567 100\n"

        assertEquals(mapOf(1L to 1664L * 1024, 123L to 45678L * 1024, 4567L to 100L * 1024), parsePsRss(output))
    }

    @ParameterizedTest
    @CsvSource(
        "Linux, ProcStatusMemory",
        "Mac OS X, PsMemory",
        "Windows 11, NoResidentMemory",
        "FreeBSD, NoResidentMemory",
    )
    fun `the reader is picked by the os name`(
        osName: String,
        reader: String,
    ) {
        assertEquals(reader, residentMemoryFor(osName)::class.simpleName)
    }

    @Test
    fun `without a reader no process's memory is known`() {
        assertEquals(emptyMap(), NoResidentMemory.of(listOf(1L, 2L)))
    }
}
