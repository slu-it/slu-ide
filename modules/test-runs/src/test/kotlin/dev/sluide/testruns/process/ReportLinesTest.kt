package dev.sluide.testruns.process

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import kotlin.io.path.appendBytes
import kotlin.io.path.appendText
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

internal class ReportLinesTest {
    @TempDir
    lateinit var dir: Path

    private val file: Path get() = dir.resolve("report")
    private lateinit var channel: FileChannel
    private val read = mutableListOf<String>()

    @BeforeEach
    fun createFile() {
        FileChannel.open(file, CREATE_NEW, WRITE).close()
        channel = FileChannel.open(file, READ)
    }

    @AfterEach
    fun closeFile() = channel.close()

    private fun lines(maxLine: Int = MAX_REPORT_LINE_BYTES) = ReportLines(channel, maxLine) { read += it }

    @Test
    fun `whole lines come in order as they are appended, a line in pieces once it is whole`() {
        val lines = lines()
        file.appendText("one\ntwo\nthr")
        lines.readAppended()
        assertEquals(listOf("one", "two"), read)

        file.appendText("e")
        lines.readAppended()
        assertEquals(listOf("one", "two"), read)

        file.appendText("e\n\nfour\n")
        lines.readAppended()
        assertEquals(listOf("one", "two", "three", "", "four"), read)
    }

    @Test
    fun `nothing appended gives nothing again`() {
        val lines = lines()
        file.appendText("one\n")

        repeat(3) { lines.readAppended() }

        assertEquals(listOf("one"), read)
    }

    @Test
    fun `a character split between two reads is decoded whole`() {
        val lines = lines()
        val bytes = "grün €\n".toByteArray(Charsets.UTF_8)

        for (byte in bytes) {
            file.appendBytes(byteArrayOf(byte))
            lines.readAppended()
        }

        assertEquals(listOf("grün €"), read)
    }

    @Test
    fun `a line longer than one read comes whole`() {
        val lines = lines()
        val long = "ä€".repeat(100_000)
        file.appendText("before\n$long\nafter\n")

        lines.readAppended()

        assertEquals(listOf("before", long, "after"), read)
    }

    @Test
    fun `a last line without a line break is not handed over`() {
        val lines = lines()
        file.appendText("whole\nunfinished")

        repeat(2) { lines.readAppended() }

        assertEquals(listOf("whole"), read)
    }

    @Test
    fun `a line over the limit is skipped whole between two good ones, one at the limit is not`() {
        val lines = lines(maxLine = 8)
        file.appendText("before\n12345678\n123456789\nafter\n")

        lines.readAppended()

        assertEquals(listOf("before", "12345678", "after"), read)
    }

    @Test
    fun `a line that grows over the limit in pieces is skipped up to its line break`() {
        val lines = lines(maxLine = 8)
        for (piece in listOf("before\n12345", "6789", "abc", "def\naf", "ter\n")) {
            file.appendText(piece)
            lines.readAppended()
            assertEquals(
                if (piece.startsWith("before")) {
                    5
                } else if (piece == "def\naf") {
                    2
                } else {
                    0
                },
                lines.held,
                piece,
            )
        }

        assertEquals(listOf("before", "after"), read)
    }

    @Test
    fun `the limit is 16 MiB`() {
        val atLimit = "x".repeat(16 * 1024 * 1024)
        val lines = lines()
        file.appendText("before\n$atLimit\n")
        file.appendText("${atLimit}x\nafter\n")

        lines.readAppended()

        assertEquals(
            listOf("before", "x ${atLimit.length}", "after"),
            read.map {
                if (it.length >
                    9
                ) {
                    "x ${it.length}"
                } else {
                    it
                }
            },
        )
    }

    @Test
    fun `a file cut shorter is read from its start again, without the line that was unfinished`() {
        val lines = lines()
        file.appendText("one\ntwo\nunfin")
        lines.readAppended()

        file.writeText("new\n")
        lines.readAppended()

        assertEquals(listOf("one", "two", "new"), read)
    }

    @Test
    fun `a file cut in the middle of a step ends the step, and the next one starts over`() {
        file.appendText("one\n" + "x".repeat(200_000) + "\n")
        val lines =
            ReportLines(channel) { line ->
                read += line
                if (line == "one") file.writeText("")
            }
        lines.readAppended()
        assertEquals(listOf("one"), read)

        file.appendText("new\n")
        lines.readAppended()

        assertEquals(listOf("one", "new"), read)
    }

    @Test
    fun `a file cut while a line over the limit was skipped is read from its start again`() {
        val lines = lines(maxLine = 8)
        file.appendText("1234567890")
        lines.readAppended()

        file.writeText("new\n")
        lines.readAppended()

        assertEquals(listOf("new"), read)
    }

    @Test
    fun `a deleted file is read on while its writer appends`() {
        val lines = lines()
        Files.newOutputStream(file, APPEND).use { writer ->
            writer.write("one\n".toByteArray())
            lines.readAppended()
            file.deleteExisting()
            writer.write("two\n".toByteArray())
            lines.readAppended()
        }

        assertEquals(listOf("one", "two"), read)
    }

    @Test
    fun `a step ends though every line it reads makes the file longer`() {
        file.appendText("start\n")
        // As a process that writes faster than the steps read; it stops only to fail this test instead of hanging it.
        val lines =
            ReportLines(channel) { line ->
                read += line
                if (read.size < 10) file.appendText("next line\n")
            }

        lines.readAppended()

        assertEquals(listOf(5), read.map { it.length })
    }
}
