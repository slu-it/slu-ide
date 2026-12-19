package dev.sluide.testruns.process

import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A test command whose output and end the test decides: [print] bytes, [close] the output, [exit]. The real pseudo
 * terminal blocks its reader until something is written or the shell ended (pty4j then ends the read), and so does
 * this one until [close]. A test may [exit] before it closes: what it printed before is then still on its way to the
 * reader, as when the reader is behind at the command's end. [stop] counts and, by default, ends the command with 143,
 * as a SIGTERM does.
 */
internal class FakeTestProcess(
    private val onStop: FakeTestProcess.() -> Unit = {
        close()
        exit(143)
    },
) : TestProcess {
    private val chunks = LinkedBlockingQueue<ByteArray>()
    private val exitCode = CompletableFuture<Int>()
    private val stopCalls = AtomicInteger()

    /** How often [stop] was called. */
    val stops: Int get() = stopCalls.get()

    /** Whether [exit] was called. */
    val exited: Boolean get() = exitCode.isDone

    fun print(text: String) = print(text.toByteArray(Charsets.UTF_8))

    fun print(bytes: ByteArray) {
        if (bytes.isNotEmpty()) chunks.put(bytes)
    }

    /** No more output: the reader sees the end once it read what came before. */
    fun close() = chunks.put(END)

    /** The read fails, as when the terminal is closed under the reader. */
    fun fail() = chunks.put(FAIL)

    fun exit(code: Int) {
        exitCode.complete(code)
    }

    override val output: InputStream =
        object : InputStream() {
            private var current = ByteArray(0)
            private var position = 0
            private var ended = false

            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
            }

            override fun read(
                buffer: ByteArray,
                offset: Int,
                length: Int,
            ): Int {
                if (ended) return -1
                if (position == current.size) {
                    val next = checkNotNull(chunks.poll(60, TimeUnit.SECONDS)) { "no output for a minute" }
                    if (next === FAIL) throw IOException("Stream closed")
                    if (next === END) {
                        ended = true
                        return -1
                    }
                    current = next
                    position = 0
                }
                val count = minOf(length, current.size - position)
                current.copyInto(buffer, offset, position, position + count)
                position += count
                return count
            }
        }

    override fun waitFor(): Int = exitCode.get(60, TimeUnit.SECONDS)

    override fun stop() {
        stopCalls.incrementAndGet()
        onStop()
    }

    private companion object {
        val END = ByteArray(0)
        val FAIL = ByteArray(0)
    }
}
