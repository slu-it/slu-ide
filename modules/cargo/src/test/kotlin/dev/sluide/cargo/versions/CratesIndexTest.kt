package dev.sluide.cargo.versions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class CratesIndexTest {
    private val requested = Collections.synchronizedList(mutableListOf<URI>())

    private fun ok(body: String) = IndexResponse(200, ByteArrayInputStream(body.toByteArray()))

    private fun indexOf(answer: (URI) -> IndexResponse) =
        CratesIndex { uri ->
            requested += uri
            answer(uri)
        }

    private fun CratesIndex.one(crate: String): IndexAnswer = versions(listOf(crate)) { false }.getValue(crate)

    @ParameterizedTest(name = "{0} is asked at {1}")
    @CsvSource(
        "a, 1/a",
        "ab, 2/ab",
        "abc, 3/a/abc",
        "rand, ra/nd/rand",
        "serde, se/rd/serde",
        "serde_json, se/rd/serde_json",
        "Serde-JSON, se/rd/serde-json",
        "ABC, 3/a/abc",
        "A, 1/a",
    )
    fun `asks the sparse index's path for the crate's name`(
        crate: String,
        path: String,
    ) {
        indexOf { ok("") }.one(crate)
        assertEquals(listOf(URI("https://index.crates.io/$path")), requested)
    }

    @Test
    fun `reads the versions and the yanked flags of the JSON lines`() {
        val body =
            """
            {"name":"x","vers":"1.0.0","deps":[],"yanked":false}
            {"name":"x","vers":"1.0.1","yanked":true}
            {"vers":"2.0.0-rc.1","yanked":false,"features":{"a":["b"]}}
            """.trimIndent()
        val answer = indexOf { ok(body) }.one("x")
        assertEquals(
            IndexAnswer.Found(
                listOf(IndexVersion("1.0.0", false), IndexVersion("1.0.1", true), IndexVersion("2.0.0-rc.1", false)),
            ),
            answer,
        )
    }

    @Test
    fun `skips lines that are no version`() {
        val body =
            listOf(
                "",
                "not json",
                "[1,2]",
                """{"yanked":false}""",
                """{"vers":5,"yanked":false}""",
                """{"vers":"1.0.0"}""",
                """{"vers":"1.1.0","yanked":"yes"}""",
                """{"vers":"1.2.0","yanked":false}""",
                """{"vers":"1.3.0","yanked":true""",
                """{"vers":"1.4.0","yanked":1}""",
                """{"vers":"1.5.0","yanked":null}""",
                """{"vers":"1.6.0","yanked":"true"}""",
            ).joinToString("\r\n")
        val answer = indexOf { ok(body) }.one("x")
        assertEquals(
            IndexAnswer.Found(listOf(IndexVersion("1.0.0", false), IndexVersion("1.2.0", false))),
            answer,
        )
    }

    @Test
    fun `answers Unknown for a 404 without reading the body`() {
        val answer = indexOf { IndexResponse(404, failingStream()) }.one("nope")
        assertEquals(IndexAnswer.Unknown, answer)
    }

    @ParameterizedTest
    @ValueSource(ints = [201, 301, 403, 429, 500, 503])
    fun `names the status of any other answer`(status: Int) {
        val answer = indexOf { IndexResponse(status, failingStream()) }.one("x")
        assertEquals(IndexAnswer.Failed("index.crates.io answered with HTTP status $status"), answer)
    }

    @Test
    fun `answers Failed when the host cannot be reached, without the URL or the cause`() {
        val answer = indexOf { throw IOException("Connection refused: https://index.crates.io/1/x?token=1") }.one("x")
        assertEquals(IndexAnswer.Failed("Could not reach index.crates.io"), answer)
    }

    @Test
    fun `answers Failed when the body breaks off`() {
        val answer = indexOf { IndexResponse(200, failingStream()) }.one("x")
        assertEquals(IndexAnswer.Failed("Could not reach index.crates.io"), answer)
    }

    @Test
    fun `closes every response`() {
        val closed = AtomicInteger()
        val index =
            indexOf {
                IndexResponse(
                    if (requested.size ==
                        1
                    ) {
                        200
                    } else {
                        404
                    },
                    ByteArrayInputStream(ByteArray(0)),
                ) { closed.incrementAndGet() }
            }
        index.versions(listOf("aa", "bb")) { false }
        assertEquals(2, closed.get())
    }

    @Test
    fun `accepts exactly 5 MiB`() {
        val line = """{"vers":"1.0.0","yanked":false}""" + "\n"
        val body = line + "\n".repeat(FIVE_MIB - line.length)
        val answer = indexOf { ok(body) }.one("big")
        assertEquals(IndexAnswer.Found(listOf(IndexVersion("1.0.0", false))), answer)
    }

    @Test
    fun `refuses more than 5 MiB and stops reading there`() {
        val read = AtomicInteger()
        val endless =
            object : InputStream() {
                override fun read(): Int {
                    read.incrementAndGet()
                    return '\n'.code
                }

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ): Int {
                    read.addAndGet(len)
                    b.fill('\n'.code.toByte(), off, off + len)
                    return len
                }
            }
        val answer = indexOf { IndexResponse(200, endless) }.one("big")
        assertEquals(IndexAnswer.Failed("index.crates.io sent more than 5 MiB for big"), answer)
        assertTrue(read.get() <= FIVE_MIB + 1 + 65536, "read ${read.get()}")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "../x", "a/b", "a?b", "a b", "a#b", "%2e%2e", "é", "a\nb", "a:b", "a@b",
            "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx",
        ],
    )
    fun `refuses names that are no crate names without asking`(crate: String) {
        val answer = indexOf { ok("") }.one(crate)
        assertEquals(IndexAnswer.Failed("Not a crate name"), answer)
        assertTrue(requested.isEmpty())
    }

    @Test
    fun `asks the first 200 crates only and says so for the rest`() {
        val names = (1..250).map { "crate$it" }
        val answers = indexOf { ok("") }.versions(names) { false }
        assertEquals(names, answers.keys.toList())
        assertEquals(200, requested.size)
        assertEquals(names.take(200), names.take(200).filter { answers[it] is IndexAnswer.Found })
        names.drop(200).forEach {
            assertEquals(IndexAnswer.Failed("Only the first 200 crates were checked"), answers[it])
        }
    }

    @Test
    fun `counts a crate once however often it is listed`() {
        val names = (1..200).map { "crate$it" } + (1..200).map { "crate$it" } + "last"
        val answers = indexOf { ok("") }.versions(names) { false }
        assertEquals(201, answers.size)
        assertEquals(IndexAnswer.Failed("Only the first 200 crates were checked"), answers["last"])
        assertEquals(200, requested.size)
    }

    @Test
    fun `asks 200 crates in full`() {
        val names = (1..200).map { "crate$it" }
        val answers = indexOf { ok("") }.versions(names) { false }
        assertTrue(answers.values.all { it is IndexAnswer.Found })
    }

    @Test
    fun `has at most 8 requests in flight`() {
        val inFlight = AtomicInteger()
        val peak = AtomicInteger()
        val release = CountDownLatch(1)
        val index =
            indexOf {
                peak.accumulateAndGet(inFlight.incrementAndGet(), ::maxOf)
                release.await(10, TimeUnit.SECONDS)
                inFlight.decrementAndGet()
                ok("")
            }
        var answers: Map<String, IndexAnswer> = emptyMap()
        val caller = thread { answers = index.versions((1..30).map { "crate$it" }) { false } }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (inFlight.get() < 8 && System.nanoTime() < deadline) Thread.sleep(5)
        assertEquals(8, inFlight.get())
        Thread.sleep(200) // negative check: a ninth request would start within this time
        assertEquals(8, peak.get())
        release.countDown()
        caller.join(10_000)
        assertEquals(30, answers.size)
        assertTrue(answers.values.all { it is IndexAnswer.Found })
        assertEquals(8, peak.get())
    }

    @Test
    fun `asks nothing once cancelled from the start`() {
        val answers = indexOf { ok("") }.versions(listOf("aa", "bb")) { true }
        assertEquals(mapOf("aa" to IndexAnswer.Failed("Cancelled"), "bb" to IndexAnswer.Failed("Cancelled")), answers)
        assertTrue(requested.isEmpty())
    }

    @Test
    fun `stops asking when cancelled in between`() {
        val names = (1..60).map { "crate$it" }
        val answers = indexOf { ok("") }.versions(names) { requested.isNotEmpty() }
        val asked = requested.size
        assertTrue(asked in 1..8, "asked $asked")
        assertEquals(asked, answers.values.count { it is IndexAnswer.Found })
        assertEquals(60 - asked, answers.values.count { it == IndexAnswer.Failed("Cancelled") })
    }

    @Test
    fun `no message holds a URL`() {
        val answers =
            indexOf { uri ->
                if (uri.path.endsWith("aa")) throw IOException(uri.toString()) else IndexResponse(500, failingStream())
            }.versions(listOf("aa", "bb")) { false }
        answers.values.forEach { assertFalse((it as IndexAnswer.Failed).message.contains("://")) }
    }

    @Test
    fun `accepts every character a crate name may hold`() {
        val answer = indexOf { ok("") }.one("azAZ09-_")
        assertEquals(IndexAnswer.Found(emptyList()), answer)
        assertEquals(listOf(URI("https://index.crates.io/az/az/azaz09-_")), requested)
    }

    @ParameterizedTest
    @ValueSource(strings = ["a`b", "a{b", "a[b", "a/b", "a:b", "a@b", "a.b", "a+b", "a b"])
    fun `refuses the characters next to the allowed ranges`(crate: String) {
        assertEquals(IndexAnswer.Failed("Not a crate name"), indexOf { ok("") }.one(crate))
    }

    @Test
    fun `asks on daemon threads so that a stuck request cannot keep the program alive`() {
        val daemon = AtomicInteger(-1)
        indexOf {
            daemon.set(if (Thread.currentThread().isDaemon) 1 else 0)
            ok("")
        }.one("x")
        assertEquals(1, daemon.get())
    }

    @Test
    fun `leaves no worker thread behind`() {
        indexOf { ok("") }.versions((1..20).map { "crate$it" }) { false }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (workers() > 0 && System.nanoTime() < deadline) Thread.sleep(10)
        assertEquals(0, workers())
    }

    private fun workers() = Thread.getAllStackTraces().keys.count { it.name == "crates-index" && it.isAlive }

    @Test
    fun `answers Cancelled and keeps the interrupt when the caller is interrupted`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        var answers: Map<String, IndexAnswer> = emptyMap()
        var interrupted = false
        val index =
            indexOf {
                started.countDown()
                try {
                    release.await(10, TimeUnit.SECONDS)
                } catch (e: InterruptedException) {
                    throw IOException("stopped")
                }
                ok("")
            }
        val caller =
            thread {
                answers = index.versions(listOf("aa", "bb")) { false }
                interrupted = Thread.currentThread().isInterrupted
            }
        assertTrue(started.await(10, TimeUnit.SECONDS))
        caller.interrupt()
        caller.join(10_000)
        release.countDown()
        assertEquals(mapOf("aa" to IndexAnswer.Failed("Cancelled"), "bb" to IndexAnswer.Failed("Cancelled")), answers)
        assertTrue(interrupted)
    }

    @Test
    fun `closing a response closes its body and runs its close action even when the body fails to close`() {
        var closed = false
        var ran = false
        val body =
            object : InputStream() {
                override fun read(): Int = -1

                override fun close() {
                    closed = true
                    throw IOException("close failed")
                }
            }
        assertThrows(IOException::class.java) { IndexResponse(200, body) { ran = true }.close() }
        assertTrue(closed)
        assertTrue(ran)
    }

    private fun failingStream() =
        object : InputStream() {
            override fun read(): Int = throw IOException("broken: https://index.crates.io/x")
        }

    private companion object {
        const val FIVE_MIB = 5 * 1024 * 1024
    }
}
