package dev.sluide.cargo.versions

import dev.sluide.backgroundtasks.BackgroundTasks
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class CrateVersionChecksTest {
    private val fx = Executors.newSingleThreadExecutor { Thread(it, "fake-fx") }
    private val requested = CopyOnWriteArrayList<URI>()
    private val log = LinkedBlockingQueue<String>()
    private val refreshed = LinkedBlockingQueue<Pair<Path, String>>()
    private val tasks = BackgroundTasks.forTests { log += it }
    private val file = Path.of("/p/Cargo.toml")
    private var answer: (URI) -> IndexResponse = { fixture(it.path.substringAfterLast('/')) }

    private fun fixture(crate: String): IndexResponse =
        IndexResponse(200, ByteArrayInputStream(javaClass.getResourceAsStream("/crates-index/$crate")!!.readAllBytes()))

    private val failures = CopyOnWriteArrayList<String>()

    private val checks =
        CrateVersionChecks
            .forTests(
                tasks,
                CratesIndex { uri ->
                    requested += uri
                    answer(uri)
                },
                onFx = { fx.execute(it) },
                showFailure = { _, message -> failures += message },
            ).apply { refresh = { refreshed += it to Thread.currentThread().name } }

    @AfterEach
    fun tearDown() {
        checks.close()
        fx.shutdownNow()
    }

    private fun manifest(vararg crates: String) =
        "[dependencies]\n" + crates.joinToString("") { "$it = \"0.4\"\n" } + "[dev-dependencies]\n"

    private fun awaitRefresh() = checkNotNull(refreshed.poll(10, TimeUnit.SECONDS)) { "refresh was not called" }

    private fun awaitLog(part: String): String {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < deadline) {
            val line = log.poll(100, TimeUnit.MILLISECONDS) ?: continue
            if (part in line) return line
        }
        error("no log line with '$part'")
    }

    private fun awaitFailures() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (failures.isEmpty() && System.nanoTime() < deadline) Thread.sleep(5)
    }

    /** Returns once everything queued on the fake FX thread so far has run. */
    private fun fxBarrier() {
        fx.submit {}.get(10, TimeUnit.SECONDS)
    }

    private fun awaitIdle() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (checks.running.get() && System.nanoTime() < deadline) Thread.sleep(5)
        assertFalse(checks.running.get())
    }

    @Test
    fun `asks only the crates of the text, each once`() {
        checks.start(file, "[dependencies]\nitoa = \"0.4\"\n[dev-dependencies]\nitoa = \"0.3\"\nanyhow = \"0.1\"\n")
        awaitRefresh()

        assertEquals(
            setOf("https://index.crates.io/it/oa/itoa", "https://index.crates.io/an/yh/anyhow"),
            requested.map { it.toString() }.toSet(),
        )
        assertEquals(2, requested.size)
    }

    @Test
    fun `running is true during the check and false after, and refresh follows on the FX thread with the file`() {
        val release = CountDownLatch(1)
        answer = {
            release.await(10, TimeUnit.SECONDS)
            fixture("itoa")
        }

        checks.start(file, manifest("itoa"))
        assertTrue(checks.running.get())
        assertEquals(1, tasks.shown.size)
        release.countDown()
        val (refreshedFile, thread) = awaitRefresh()

        assertEquals(file, refreshedFile)
        assertEquals("fake-fx", thread)
        assertFalse(checks.running.get())
        assertTrue(checks.cache.get("itoa") is IndexAnswer.Found, "the cache was filled before the refresh")
    }

    @Test
    fun `a start while a check runs is ignored`() {
        val release = CountDownLatch(1)
        answer = {
            release.await(10, TimeUnit.SECONDS)
            fixture("itoa")
        }
        checks.start(file, manifest("itoa"))

        checks.start(file, manifest("anyhow"))
        release.countDown()
        awaitRefresh()

        assertEquals(listOf("https://index.crates.io/it/oa/itoa"), requested.map { it.toString() })
        assertNull(refreshed.poll(200, TimeUnit.MILLISECONDS), "one refresh") // absence of a second one
    }

    @Test
    fun `cancel stops before the remaining crates and fills nothing`() {
        val reached = CountDownLatch(1)
        val release = CountDownLatch(1)
        answer = {
            reached.countDown()
            release.await(10, TimeUnit.SECONDS)
            fixture("itoa")
        }
        val crates = (1..20).map { "crate$it" }.toTypedArray()
        checks.start(file, manifest(*crates))
        reached.await(10, TimeUnit.SECONDS)

        tasks.shown.single().cancel()
        release.countDown()
        awaitLog("cancelled after")
        awaitIdle()

        assertTrue(requested.size < 20, "the crates not yet asked were skipped: ${requested.size}")
        // Each of the 8 asked crates was answered Found before the cancel: only the guard keeps them out.
        assertTrue((1..20).all { checks.cache.get("crate$it") == null }, "a cancelled check fills nothing")
        assertNull(refreshed.poll(200, TimeUnit.MILLISECONDS), "no refresh after a cancel") // absence
        fxBarrier()
        assertEquals(emptyList<String>(), failures.toList(), "a cancel shows nothing")
    }

    @Test
    fun `when no crate is answered the task fails with the host only`() {
        answer = { throw IOException("https://index.crates.io/it/oa/itoa?token=secret refused") }

        checks.start(file, manifest("itoa", "anyhow"))
        val line = awaitLog("failed after")

        assertTrue(line.endsWith("Checking crate versions: Could not reach index.crates.io"), line)
        awaitIdle()
        awaitFailures()
        assertEquals(listOf("Could not reach index.crates.io."), failures.toList())
        assertNull(refreshed.poll(200, TimeUnit.MILLISECONDS), "nothing to refresh") // absence
    }

    @Test
    fun `a partial failure is silent`() {
        answer = { if (it.path.endsWith("itoa")) fixture("itoa") else throw IOException("down") }

        checks.start(file, manifest("itoa", "anyhow"))
        awaitRefresh()
        val line = awaitLog("finished in")

        assertTrue(line.endsWith("Checking crate versions"), line)
        assertTrue(checks.cache.get("itoa") is IndexAnswer.Found)
        assertNull(checks.cache.get("anyhow"))
        fxBarrier()
        assertEquals(emptyList<String>(), failures.toList(), "a partial failure shows nothing")
    }

    @Test
    fun `a manifest without crates ends without a failure`() {
        checks.start(file, "[package]\nname = \"x\"\n")

        awaitLog("finished in")
        awaitIdle()

        assertEquals(emptyList<URI>(), requested)
    }

    @Test
    fun `a second check replaces the earlier answers`() {
        checks.start(file, manifest("itoa"))
        awaitRefresh()
        val first = checks.cache.get("itoa")
        answer = { IndexResponse(200, ByteArrayInputStream("""{"vers":"9.9.9","yanked":false}""".toByteArray())) }

        checks.start(file, manifest("itoa"))
        awaitRefresh()

        assertEquals(IndexAnswer.Found(listOf(IndexVersion("9.9.9", false))), checks.cache.get("itoa"))
        assertTrue(first != checks.cache.get("itoa"))
    }

    @Test
    fun `close cancels a running check and clears the cache`() {
        checks.start(file, manifest("itoa"))
        awaitRefresh()
        val reached = CountDownLatch(1)
        val release = CountDownLatch(1)
        answer = {
            reached.countDown()
            release.await(10, TimeUnit.SECONDS)
            fixture("anyhow")
        }
        checks.start(file, manifest("anyhow"))
        reached.await(10, TimeUnit.SECONDS)

        checks.close()
        release.countDown()
        awaitIdle()

        assertNull(checks.cache.get("itoa"))
        assertNull(checks.cache.get("anyhow"), "a closed window's check fills nothing")
        assertNull(refreshed.poll(200, TimeUnit.MILLISECONDS), "no refresh in a closed window") // absence
    }

    @Test
    fun `close stops the crates not yet asked`() {
        val reached = CountDownLatch(1)
        val release = CountDownLatch(1)
        answer = {
            reached.countDown()
            release.await(10, TimeUnit.SECONDS)
            fixture("itoa")
        }
        checks.start(file, manifest(*(1..20).map { "crate$it" }.toTypedArray()))
        reached.await(10, TimeUnit.SECONDS)

        checks.close()
        release.countDown()
        awaitIdle()

        assertTrue(requested.size < 20, "the crates not yet asked were skipped: ${requested.size}")
    }

    @Test
    fun `a start after close does nothing`() {
        checks.close()

        checks.start(file, manifest("itoa"))

        Thread.sleep(100) // nothing to wait for: the absence of a request
        assertEquals(emptyList<URI>(), requested)
        assertFalse(checks.running.get())
    }

    @Test
    fun `no refresh follows when the window closes between the answers and the refresh`() {
        val blocked = CountDownLatch(1)
        fx.execute { blocked.await(10, TimeUnit.SECONDS) }
        checks.start(file, manifest("itoa"))
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (checks.cache.get("itoa") == null && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue(checks.cache.get("itoa") != null, "the answers are in")

        checks.close()
        blocked.countDown()

        assertNull(refreshed.poll(300, TimeUnit.MILLISECONDS), "no refresh in a closed window") // absence
    }

    @Test
    fun `a check that throws ends its task and frees the window, the throw is logged once by the task only`() {
        val escaped = CopyOnWriteArrayList<Throwable>()
        val throwing =
            CrateVersionChecks.forTests(
                tasks,
                lookup = { _, _ -> error("boom") },
                onFx = { fx.execute(it) },
                background = { work ->
                    Thread.startVirtualThread {
                        try {
                            work.run()
                        } catch (t: Throwable) {
                            escaped += t
                        }
                    }
                },
            )

        throwing.start(file, manifest("itoa"))
        awaitLog("failed after")

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (throwing.running.get() && System.nanoTime() < deadline) Thread.sleep(5)
        assertFalse(throwing.running.get())
        assertEquals(0, tasks.shown.size, "the row ended")
        assertEquals(emptyList<Throwable>(), escaped.toList(), "the thread's own handler logs nothing a second time")
    }

    @Test
    fun `checks of a test that names no index never reach crates io`() {
        val without =
            CrateVersionChecks.forTests(tasks, onFx = { fx.execute(it) }, showFailure = { _, m ->
                failures +=
                    m
            })

        without.start(file, manifest("itoa"))
        awaitFailures()

        assertEquals(listOf("No index in this test."), failures.toList())
    }

    @Test
    fun `closing a running check ends its row as cancelled`() {
        val release = CountDownLatch(1)
        answer = {
            release.await(10, TimeUnit.SECONDS)
            fixture("itoa")
        }
        checks.start(file, manifest("itoa"))

        checks.close()
        release.countDown()

        awaitLog("cancelled after")
    }

    @Test
    fun `a closed window's cache is never filled, also when its tasks were abandoned first`() {
        val release = CountDownLatch(1)
        answer = {
            release.await(10, TimeUnit.SECONDS)
            fixture("itoa")
        }
        checks.start(file, manifest("itoa"))
        // The window closes its tasks before its beans: the task's cancel then does nothing.
        tasks.close()

        checks.close()
        release.countDown()
        awaitIdle()

        assertNull(checks.cache.get("itoa"))
    }
}
