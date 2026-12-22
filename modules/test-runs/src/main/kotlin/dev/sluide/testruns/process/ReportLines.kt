package dev.sluide.testruns.process

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** The longest line of a report file in bytes; a longer one is skipped. */
internal const val MAX_REPORT_LINE_BYTES = 16 * 1024 * 1024

/**
 * Reads the lines another process appends to the file of [channel], step by step ([readAppended]), and hands each whole
 * line to [emit], decoded as UTF-8 and without its line break. A line over [maxLine] bytes is skipped, not held; a last
 * line without a line break is not handed over. A file cut shorter than it was read is read from its start again.
 */
internal class ReportLines(
    private val channel: FileChannel,
    private val maxLine: Int = MAX_REPORT_LINE_BYTES,
    private val emit: (String) -> Unit,
) {
    private val buffer = ByteBuffer.allocate(64 * 1024)

    /** Up to where the file was read. */
    private var position = 0L

    /** What was read of the line that has no line break yet. */
    private var line = ByteArrayOutputStream()

    /** Whether that line is over [maxLine]: the rest up to its line break is dropped. */
    private var skipping = false

    /** How many bytes of an unfinished line are held. */
    internal val held: Int get() = line.size()

    /**
     * Reads on from where the last call ended up to the file's size at this call, so that it returns even while another
     * process appends without end.
     */
    fun readAppended() {
        val end = channel.size()
        if (end < position) {
            position = 0
            startLine()
        }
        while (position < end) {
            val count = channel.read(buffer.clear(), position)
            // The file was cut meanwhile: the next call starts over.
            if (count < 0) return
            position += count
            take(buffer.array(), count)
        }
    }

    /** The first [count] of [bytes], the next part of the file; a line break is never part of a longer character. */
    private fun take(
        bytes: ByteArray,
        count: Int,
    ) {
        var start = 0
        for (index in 0 until count) {
            if (bytes[index] != LINE_BREAK) continue
            add(bytes, start, index)
            if (!skipping) emit(line.toString(Charsets.UTF_8))
            startLine()
            start = index + 1
        }
        add(bytes, start, count)
    }

    private fun add(
        bytes: ByteArray,
        from: Int,
        to: Int,
    ) {
        if (line.size() + to - from > maxLine) {
            skipping = true
            line = ByteArrayOutputStream()
        }
        if (!skipping) line.write(bytes, from, to - from)
    }

    private fun startLine() {
        line = ByteArrayOutputStream()
        skipping = false
    }

    private companion object {
        const val LINE_BREAK = '\n'.code.toByte()
    }
}
